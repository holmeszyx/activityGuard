package com.kotlin.handle

import com.kotlin.asm.AsmReMapper
import com.kotlin.asm.MyClassRemapper
import com.kotlin.model.ActivityGuardExtension
import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFile
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import util.ObfuscatorUtil
import util.getClassDirAndName
import util.inRegex
import util.toPatterns
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream

/**
 * Created by DengLongFei
 * 2024/12/26
 */
class HandleClassFile(
    private val allJars: MutableList<RegularFile>,
    private val allDirectories: MutableList<Directory>,
    private val outputFile: File,
    private val classMapping: LinkedHashMap<String, String>,
    private val actGuard: ActivityGuardExtension,
) {

    private val jarPaths = mutableSetOf<String>()

    private val whitePatterns by lazy {
        actGuard.whiteClassList.toPatterns()
    }

    private val obfuscatorPatterns by lazy {
        actGuard.otherClassList.toPatterns()
    }

    private lateinit var obfuscatorUtil: ObfuscatorUtil

    /**
     * 修改class文件
     */
    fun chaneClassFile(obfuscator: ObfuscatorUtil) {
        println("----------" + outputFile.absolutePath)
        obfuscatorUtil = obfuscator
        obfuscatorUtil.initMap(classMapping)
        appendComponentClassMapping()
        val asmReMapper = AsmReMapper(classMapping, actGuard, obfuscatorUtil)
        val jarOutputStream = JarOutputStream(
            BufferedOutputStream(
                FileOutputStream(
                    outputFile
                )
            )
        )
        // 处理 JAR 文件
        allJars.forEach { file ->
            processJarWithASM(file.asFile, jarOutputStream, asmReMapper)
        }

        // 处理目录
        allDirectories.forEach { dir ->
            processDirectoryWithASM(dir.asFile, jarOutputStream, asmReMapper)
        }
        jarOutputStream.close()
    }

    private fun appendComponentClassMapping() {
        val scanner = ComponentClassScanner(
            allJars.map { it.asFile },
            allDirectories.map { it.asFile }
        )
        val scanResult = scanner.scan()
        obfuscatorUtil.addExistingClassNames(scanResult.allClasses)
        scanResult.targetClasses.forEach { className ->
            if (classMapping.containsKey(className)
                || ComponentClassScanner.isOfficialPackage(className)
                || isWhitelisted(className)
            ) {
                return@forEach
            }
            classMapping[className] = obfuscateScannedClass(className, scanResult.allClasses)
        }
    }

    private fun isWhitelisted(className: String): Boolean {
        if (inRegex(whitePatterns, className)) {
            return true
        }
        val (dir, simpleName) = getClassDirAndName(className, "/")
        if (simpleName.startsWith("Hilt_")) {
            val targetSimpleName = simpleName.removePrefix("Hilt_")
            val targetClassName = if (dir.isNotEmpty()) {
                "$dir/$targetSimpleName"
            } else {
                targetSimpleName
            }
            if (inRegex(whitePatterns, targetClassName)) {
                return true
            }
        }
        return false
    }

    private fun obfuscateScannedClass(className: String, allClasses: Set<String>): String {
        if (!className.contains("$")) {
            return obfuscatorUtil.getObfuscatedClassName(className)
        }
        val targetPackage = resolveInnerClassTargetPackage(className, allClasses)
        return obfuscatorUtil.getObfuscatedClassNameInPackage(className, targetPackage)
    }

    private fun resolveInnerClassTargetPackage(className: String, allClasses: Set<String>): String {
        var splitIndex = className.lastIndexOf('$')
        while (splitIndex > 0) {
            val prefix = className.substring(0, splitIndex)
            val mappedPrefix = classMapping[prefix]
            if (mappedPrefix != null) {
                return getClassDirAndName(mappedPrefix, "/").first
            }
            splitIndex = className.lastIndexOf('$', splitIndex - 1)
        }

        val outerClass = className.substringBefore("$")
        if (allClasses.contains(outerClass)
            && !ComponentClassScanner.isOfficialPackage(outerClass)
            && !inRegex(whitePatterns, outerClass)
            && inRegex(obfuscatorPatterns, outerClass)
        ) {
            val mappedOuter = obfuscatorUtil.getObfuscatedClassName(outerClass)
            classMapping[outerClass] = mappedOuter
            return getClassDirAndName(mappedOuter, "/").first
        }

        return getClassDirAndName(outerClass, "/").first
    }

    private fun JarOutputStream.writeEntity(name: String, inputStream: InputStream) {
        if (!jarPaths.contains(name)) {
            putNextEntry(JarEntry(name))
            inputStream.copyTo(this)
            closeEntry()
            jarPaths.add(name)
        }
    }

    private fun JarOutputStream.writeEntity(relativePath: String, byteArray: ByteArray) {
        if (!jarPaths.contains(relativePath)) {
            putNextEntry(JarEntry(relativePath))
            write(byteArray)
            closeEntry()
            jarPaths.add(relativePath)
        }
    }

    /**
     * 处理jar
     */
    private fun processJarWithASM(
        inputJar: File,
        jarOutput: JarOutputStream,
        asmReMapper: AsmReMapper
    ) {
        val jarFile = JarFile(inputJar)
        jarFile.entries().iterator().forEach { jarEntry ->
            val entryName = jarEntry.name
            if (entryName.endsWith(".class")) {
                jarFile.getInputStream(jarEntry).use {
                    // 对类文件应用 ASM 处理
                    val classReader = ClassReader(it)
                    val classWriter = ClassWriter(ClassWriter.COMPUTE_MAXS)
                    val classVisitor = MyClassRemapper(
                        classWriter,
                        asmReMapper
                    )
                    classReader.accept(classVisitor, ClassReader.EXPAND_FRAMES)
                    jarOutput.writeEntity(jarEntry.name, classWriter.toByteArray())
                }
            } else {
                // 非类文件直接复制
                jarFile.getInputStream(jarEntry).use { inputStream ->
                    jarOutput.writeEntity(jarEntry.name, inputStream)
                }
            }
        }
        jarFile.close()
    }

    /**
     * 处理目录
     */
    private fun processDirectoryWithASM(
        inputDir: File,
        jarOutput: JarOutputStream,
        asmReMapper: AsmReMapper
    ) {
        inputDir.walkTopDown().forEach { file ->
            if (file.isFile && file.extension == "class") {
                val relativePath = file.relativeTo(inputDir).path
                file.inputStream().use { inputStream ->
                    val classReader = ClassReader(inputStream)
                    val classWriter = ClassWriter(ClassWriter.COMPUTE_MAXS)
                    val classVisitor = MyClassRemapper(
                        classWriter,
                        asmReMapper
                    )
                    classReader.accept(classVisitor, ClassReader.EXPAND_FRAMES)
                    jarOutput.writeEntity(
                        relativePath,
                        classWriter.toByteArray()
                    )
                }
            } else if (file.isFile) {
                file.inputStream().use { inputStream ->
                    jarOutput.writeEntity(
                        file.relativeTo(inputDir).path,
                        inputStream
                    )
                }
            }
        }
    }
}
