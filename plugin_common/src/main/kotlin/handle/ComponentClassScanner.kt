package com.kotlin.handle

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Opcodes
import java.io.File
import java.io.InputStream
import java.util.jar.JarFile

internal data class ComponentScanResult(
    val allClasses: Set<String>,
    val targetClasses: Set<String>
)

internal class ComponentClassScanner(
    private val jarFiles: List<File>,
    private val directories: List<File>
) {

    fun scan(): ComponentScanResult {
        val superClassMap = LinkedHashMap<String, String?>()
        jarFiles.forEach { scanJar(it, superClassMap) }
        directories.forEach { scanDirectory(it, superClassMap) }

        val cache = hashMapOf<String, Boolean>()
        val targetClasses = superClassMap.keys
            .filter { className ->
                !isOfficialPackage(className) &&
                        isTargetSubclass(className, superClassMap, cache, hashSetOf())
            }
            .sortedWith(compareBy<String>({ it.count { ch -> ch == '$' } }, { it }))
            .toCollection(LinkedHashSet())

        return ComponentScanResult(
            allClasses = superClassMap.keys,
            targetClasses = targetClasses
        )
    }

    private fun scanJar(inputJar: File, superClassMap: MutableMap<String, String?>) {
        JarFile(inputJar).use { jarFile ->
            jarFile.entries().iterator().forEach { jarEntry ->
                if (!jarEntry.isDirectory && jarEntry.name.endsWith(".class")) {
                    jarFile.getInputStream(jarEntry).use { inputStream ->
                        readClassInfo(inputStream)?.also { (name, superName) ->
                            superClassMap.putIfAbsent(name, superName)
                        }
                    }
                }
            }
        }
    }

    private fun scanDirectory(inputDir: File, superClassMap: MutableMap<String, String?>) {
        inputDir.walkTopDown().forEach { file ->
            if (file.isFile && file.extension == "class") {
                file.inputStream().use { inputStream ->
                    readClassInfo(inputStream)?.also { (name, superName) ->
                        superClassMap.putIfAbsent(name, superName)
                    }
                }
            }
        }
    }

    private fun readClassInfo(inputStream: InputStream): Pair<String, String?>? {
        var className: String? = null
        var superName: String? = null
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
        }, ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
        return className?.let { it to superName }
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
    }
}
