package com.kotlin.handle

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Opcodes
import java.io.File
import java.io.InputStream
import java.util.jar.JarFile

internal data class ComponentScanResult(
    val allClasses: Set<String>,
    val superClassMap: Map<String, String?>,
    val targetClasses: Set<String>,
    val anonymousClasses: Set<String>
)

internal class ComponentClassScanner(
    private val jarFiles: List<File>,
    private val directories: List<File>
) {

    private data class ScannedClassInfo(
        val name: String,
        val superName: String?,
        val isAnonymous: Boolean
    )

    fun scan(): ComponentScanResult {
        val superClassMap = LinkedHashMap<String, String?>()
        val detectedAnonymous = hashSetOf<String>()
        jarFiles.forEach { scanJar(it, superClassMap, detectedAnonymous) }
        directories.forEach { scanDirectory(it, superClassMap, detectedAnonymous) }

        val cache = hashMapOf<String, Boolean>()
        val targetClasses = superClassMap.keys
            .filter { className ->
                !isOfficialPackage(className) &&
                        isTargetSubclass(className, superClassMap, cache, hashSetOf())
            }
            .sortedWith(compareBy<String>({ it.count { ch -> ch == '$' } }, { it }))
            .toCollection(LinkedHashSet())

        val anonymousClasses = targetClasses
            .filterTo(linkedSetOf()) { className ->
                detectedAnonymous.contains(className) || isAnonymousClassName(className)
            }

        return ComponentScanResult(
            allClasses = superClassMap.keys,
            superClassMap = superClassMap,
            targetClasses = targetClasses,
            anonymousClasses = anonymousClasses
        )
    }

    private fun scanJar(
        inputJar: File,
        superClassMap: MutableMap<String, String?>,
        detectedAnonymous: MutableSet<String>
    ) {
        JarFile(inputJar).use { jarFile ->
            jarFile.entries().iterator().forEach { jarEntry ->
                if (!jarEntry.isDirectory && jarEntry.name.endsWith(".class")) {
                    jarFile.getInputStream(jarEntry).use { inputStream ->
                        readClassInfo(inputStream)?.also { info ->
                            if (superClassMap.putIfAbsent(info.name, info.superName) == null && info.isAnonymous) {
                                detectedAnonymous.add(info.name)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun scanDirectory(
        inputDir: File,
        superClassMap: MutableMap<String, String?>,
        detectedAnonymous: MutableSet<String>
    ) {
        inputDir.walkTopDown().forEach { file ->
            if (file.isFile && file.extension == "class") {
                file.inputStream().use { inputStream ->
                    readClassInfo(inputStream)?.also { info ->
                        if (superClassMap.putIfAbsent(info.name, info.superName) == null && info.isAnonymous) {
                            detectedAnonymous.add(info.name)
                        }
                    }
                }
            }
        }
    }

    private fun readClassInfo(inputStream: InputStream): ScannedClassInfo? {
        var className: String? = null
        var superName: String? = null
        var hasOuterClass = false
        var isSelfAnonymousInner = false
        ClassReader(inputStream).accept(object : ClassVisitor(Opcodes.ASM9) {
            override fun visit(
                version: Int,
                access: Int,
                name: String?,
                signature: String?,
                superNameValue: String?,
                interfaces: Array<out String>?
            ) {
                className = name
                superName = superNameValue
            }

            override fun visitOuterClass(owner: String?, name: String?, descriptor: String?) {
                hasOuterClass = true
            }

            override fun visitInnerClass(
                name: String?,
                outerName: String?,
                innerName: String?,
                access: Int
            ) {
                if (name != null && name == className && innerName == null) {
                    isSelfAnonymousInner = true
                }
            }
        }, ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)

        val resolvedName = className ?: return null
        val isAnonymous = isSelfAnonymousInner
                || hasOuterClass
                || isAnonymousClassName(resolvedName)
        return ScannedClassInfo(resolvedName, superName, isAnonymous)
    }

    private fun isTargetSubclass(
        className: String,
        superClassMap: Map<String, String?>,
        cache: MutableMap<String, Boolean>,
        visiting: MutableSet<String>
    ): Boolean {
        cache[className]?.let {
            return it
        }
        if (!visiting.add(className)) {
            return false
        }

        val result = if (isTargetBaseClass(className)) {
            true
        } else {
            val superName = superClassMap[className]
            !superName.isNullOrEmpty() &&
                    isTargetSubclass(superName, superClassMap, cache, visiting)
        }

        visiting.remove(className)
        cache[className] = result
        return result
    }

    private fun isTargetBaseClass(className: String): Boolean {
        return className == listenableWorkerClassName
                || (className.startsWith(androidxWorkPrefix) && className.endsWith("Worker"))
                || broadcastReceiverBaseClasses.contains(className)
    }

    companion object {
        private const val listenableWorkerClassName = "androidx/work/ListenableWorker"
        private const val androidxWorkPrefix = "androidx/work/"
        private val broadcastReceiverBaseClasses = setOf(
            "android/content/BroadcastReceiver",
            "android/appwidget/AppWidgetProvider",
            "android/app/admin/DeviceAdminReceiver",
            "android/app/admin/DelegatedAdminReceiver",
            "android/service/restrictions/RestrictionsReceiver"
        )
        private val officialPackagePrefixes = listOf(
            "androidx/",
            "android/",
            "com/google/"
        )

        fun isOfficialPackage(className: String): Boolean {
            return officialPackagePrefixes.any { className.startsWith(it) }
        }

        fun isAnonymousClassName(className: String): Boolean {
            if (!className.contains("$")) {
                return false
            }
            val suffix = className.substringAfterLast('$')
            return suffix.isNotEmpty() && suffix.all { it.isDigit() }
        }
    }
}
