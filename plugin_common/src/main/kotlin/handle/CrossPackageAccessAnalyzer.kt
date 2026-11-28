package com.kotlin.handle

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.Handle
import org.objectweb.asm.Label
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import util.getClassDirAndName
import java.io.File
import java.io.InputStream
import java.util.jar.JarFile

internal data class MemberKey(
    val owner: String,
    val name: String,
    val descriptor: String
)

internal data class CrossPackageAccessPlan(
    val classesToMakePublic: Set<String> = emptySet(),
    val membersOwnerToPublicize: Set<String> = emptySet(),
    val fieldsToMakePublic: Set<MemberKey> = emptySet(),
    val methodsToMakePublic: Set<MemberKey> = emptySet()
)

internal class CrossPackageAccessAnalyzer(
    private val jarFiles: List<File>,
    private val directories: List<File>,
    private val classMapping: Map<String, String>,
    private val superClassMap: Map<String, String?>
) {

    fun analyze(): CrossPackageAccessPlan {
        val movedInnerClasses = findMovedInnerClasses()
        if (movedInnerClasses.isEmpty()) {
            return CrossPackageAccessPlan()
        }

        val classesToMakePublic = hashSetOf<String>()
        val membersOwnerToPublicize = hashSetOf<String>()
        val fieldsToMakePublic = hashSetOf<MemberKey>()
        val methodsToMakePublic = hashSetOf<MemberKey>()
        val enclosingClassesToScan = hashSetOf<String>()

        movedInnerClasses.forEach { movedClass ->
            classesToMakePublic.add(movedClass)
            membersOwnerToPublicize.add(movedClass)
            val movedMappedPkg = mappedPackageOf(movedClass)
            var splitIndex = movedClass.lastIndexOf('$')
            while (splitIndex > 0) {
                val enclosing = movedClass.substring(0, splitIndex)
                if (superClassMap.containsKey(enclosing) && mappedPackageOf(enclosing) != movedMappedPkg) {
                    enclosingClassesToScan.add(enclosing)
                }
                splitIndex = movedClass.lastIndexOf('$', splitIndex - 1)
            }
        }

        val subClassMap = hashMapOf<String, MutableList<String>>()
        superClassMap.forEach { (child, parent) ->
            if (!parent.isNullOrEmpty()) {
                subClassMap.getOrPut(parent) { arrayListOf() }.add(child)
            }
        }

        val targetEntries = hashSetOf<String>()
        movedInnerClasses.forEach { targetEntries.add("$it.class") }
        enclosingClassesToScan.forEach { targetEntries.add("$it.class") }

        val visitedEntries = hashSetOf<String>()
        val inspect: (String, InputStream) -> Unit = { entryName, inputStream ->
            if (targetEntries.contains(entryName) && visitedEntries.add(entryName)) {
                val className = entryName.removeSuffix(".class")
                if (movedInnerClasses.contains(className)) {
                    inspectMovedClass(
                        className = className,
                        inputStream = inputStream,
                        subClassMap = subClassMap,
                        classesToMakePublic = classesToMakePublic,
                        fieldsToMakePublic = fieldsToMakePublic,
                        methodsToMakePublic = methodsToMakePublic
                    )
                } else if (enclosingClassesToScan.contains(className)) {
                    inspectEnclosingClass(
                        inputStream = inputStream,
                        movedInnerClasses = movedInnerClasses,
                        fieldsToMakePublic = fieldsToMakePublic,
                        methodsToMakePublic = methodsToMakePublic
                    )
                }
            }
        }

        jarFiles.forEach { jarFile ->
            JarFile(jarFile).use { jar ->
                jar.entries().iterator().forEach { entry ->
                    if (!entry.isDirectory && targetEntries.contains(entry.name)) {
                        jar.getInputStream(entry).use { inputStream ->
                            inspect(entry.name, inputStream)
                        }
                    }
                }
            }
        }

        directories.forEach { dir ->
            dir.walkTopDown().forEach { file ->
                if (file.isFile && file.extension == "class") {
                    val entryName = file.relativeTo(dir).path.replace(File.separatorChar, '/')
                    if (targetEntries.contains(entryName)) {
                        file.inputStream().use { inputStream ->
                            inspect(entryName, inputStream)
                        }
                    }
                }
            }
        }

        return CrossPackageAccessPlan(
            classesToMakePublic = classesToMakePublic,
            membersOwnerToPublicize = membersOwnerToPublicize,
            fieldsToMakePublic = fieldsToMakePublic,
            methodsToMakePublic = methodsToMakePublic
        )
    }

    private fun findMovedInnerClasses(): Set<String> {
        val result = linkedSetOf<String>()
        superClassMap.keys.forEach { className ->
            if (!hasMappedInnerClassPrefix(className)) {
                return@forEach
            }
            val origPkg = getClassDirAndName(className, "/").first
            val mappedPkg = mappedPackageOf(className)
            val outerPkg = mappedPackageOf(className.substringBefore("$"))
            if (mappedPkg != origPkg || mappedPkg != outerPkg) {
                result.add(className)
            }
        }
        return result
    }

    private fun hasMappedInnerClassPrefix(className: String): Boolean {
        if (!className.contains("$")) {
            return false
        }
        if (classMapping.containsKey(className)) {
            return true
        }
        var splitIndex = className.lastIndexOf('$')
        while (splitIndex > 0) {
            val prefix = className.substring(0, splitIndex)
            if (prefix.contains("$") && classMapping.containsKey(prefix)) {
                return true
            }
            splitIndex = className.lastIndexOf('$', splitIndex - 1)
        }
        return false
    }

    private fun resolveMappedClassName(origName: String): String {
        classMapping[origName]?.let {
            return it
        }
        if (origName.contains("$")) {
            var splitIndex = origName.lastIndexOf('$')
            while (splitIndex > 0) {
                val prefix = origName.substring(0, splitIndex)
                val mappedPrefix = classMapping[prefix]
                if (mappedPrefix != null) {
                    return mappedPrefix + origName.substring(splitIndex)
                }
                splitIndex = origName.lastIndexOf('$', splitIndex - 1)
            }
        }
        return origName
    }

    private fun mappedPackageOf(origName: String): String {
        return getClassDirAndName(resolveMappedClassName(origName), "/").first
    }

    private fun inspectMovedClass(
        className: String,
        inputStream: InputStream,
        subClassMap: Map<String, List<String>>,
        classesToMakePublic: MutableSet<String>,
        fieldsToMakePublic: MutableSet<MemberKey>,
        methodsToMakePublic: MutableSet<MemberKey>
    ) {
        val origPkg = getClassDirAndName(className, "/").first
        val mappedPkg = mappedPackageOf(className)

        fun isCrossPackageFromMoved(owner: String?): Boolean {
            if (owner.isNullOrEmpty() || owner == className) {
                return false
            }
            val ownerOrigPkg = getClassDirAndName(owner, "/").first
            return ownerOrigPkg == origPkg && mappedPackageOf(owner) != mappedPkg
        }

        fun recordClassRef(internalName: String?) {
            if (internalName.isNullOrEmpty()) {
                return
            }
            if (internalName.startsWith("[")) {
                val element = Type.getType(internalName).elementType
                if (element.sort == Type.OBJECT) {
                    recordClassRef(element.internalName)
                }
                return
            }
            if (isCrossPackageFromMoved(internalName)) {
                classesToMakePublic.add(internalName)
            }
        }

        fun recordTypeRef(type: Type) {
            when (type.sort) {
                Type.OBJECT -> recordClassRef(type.internalName)
                Type.ARRAY -> recordTypeRef(type.elementType)
                Type.METHOD -> {
                    type.argumentTypes.forEach { recordTypeRef(it) }
                    recordTypeRef(type.returnType)
                }
            }
        }

        fun recordDescriptorRef(descriptor: String?) {
            if (descriptor.isNullOrEmpty()) {
                return
            }
            recordTypeRef(Type.getType(descriptor))
        }

        fun recordFieldAccess(owner: String?, name: String?, descriptor: String?) {
            if (owner.isNullOrEmpty() || name.isNullOrEmpty() || descriptor.isNullOrEmpty()) {
                return
            }
            recordDescriptorRef(descriptor)
            if (!isCrossPackageFromMoved(owner)) {
                return
            }
            classesToMakePublic.add(owner)
            var current: String? = owner
            val seen = hashSetOf<String>()
            while (!current.isNullOrEmpty()
                && seen.add(current)
                && getClassDirAndName(current, "/").first == origPkg
            ) {
                fieldsToMakePublic.add(MemberKey(current, name, descriptor))
                current = superClassMap[current]
            }
        }

        fun recordMethodAccess(owner: String?, name: String?, descriptor: String?) {
            if (owner.isNullOrEmpty() || name.isNullOrEmpty() || descriptor.isNullOrEmpty()) {
                return
            }
            recordDescriptorRef(descriptor)
            if (owner.startsWith("[")) {
                recordClassRef(owner)
                return
            }
            if (!isCrossPackageFromMoved(owner)) {
                return
            }
            classesToMakePublic.add(owner)
            val hierarchyRoots = arrayListOf<String>()
            var current: String? = owner
            val seen = hashSetOf<String>()
            while (!current.isNullOrEmpty()
                && seen.add(current)
                && getClassDirAndName(current, "/").first == origPkg
            ) {
                methodsToMakePublic.add(MemberKey(current, name, descriptor))
                hierarchyRoots.add(current)
                current = superClassMap[current]
            }
            if (name != "<init>") {
                val queue = ArrayDeque(hierarchyRoots)
                val visitedSubs = hashSetOf<String>()
                while (queue.isNotEmpty()) {
                    val parent = queue.removeFirst()
                    subClassMap[parent]?.forEach { child ->
                        if (visitedSubs.add(child)) {
                            methodsToMakePublic.add(MemberKey(child, name, descriptor))
                            queue.addLast(child)
                        }
                    }
                }
            }
        }

        ClassReader(inputStream).accept(object : ClassVisitor(Opcodes.ASM9) {
            override fun visit(
                version: Int,
                access: Int,
                name: String?,
                signature: String?,
                superName: String?,
                interfaces: Array<out String>?
            ) {
                recordClassRef(superName)
                interfaces?.forEach { recordClassRef(it) }
            }

            override fun visitOuterClass(owner: String?, name: String?, descriptor: String?) {
                recordClassRef(owner)
            }

            override fun visitNestHost(nestHost: String?) {
                recordClassRef(nestHost)
            }

            override fun visitField(
                access: Int,
                name: String?,
                descriptor: String?,
                signature: String?,
                value: Any?
            ): FieldVisitor? {
                recordDescriptorRef(descriptor)
                return null
            }

            override fun visitMethod(
                access: Int,
                name: String?,
                descriptor: String?,
                signature: String?,
                exceptions: Array<out String>?
            ): MethodVisitor {
                recordDescriptorRef(descriptor)
                exceptions?.forEach { recordClassRef(it) }
                return object : MethodVisitor(Opcodes.ASM9) {
                    override fun visitTypeInsn(opcode: Int, type: String?) {
                        recordClassRef(type)
                    }

                    override fun visitFieldInsn(
                        opcode: Int,
                        owner: String?,
                        name: String?,
                        descriptor: String?
                    ) {
                        recordFieldAccess(owner, name, descriptor)
                    }

                    override fun visitMethodInsn(
                        opcode: Int,
                        owner: String?,
                        name: String?,
                        descriptor: String?,
                        isInterface: Boolean
                    ) {
                        recordMethodAccess(owner, name, descriptor)
                    }

                    override fun visitInvokeDynamicInsn(
                        name: String?,
                        descriptor: String?,
                        bootstrapMethodHandle: Handle?,
                        vararg bootstrapMethodArguments: Any?
                    ) {
                        recordDescriptorRef(descriptor)
                        bootstrapMethodHandle?.let {
                            recordMethodAccess(it.owner, it.name, it.desc)
                        }
                        bootstrapMethodArguments.forEach { arg ->
                            when (arg) {
                                is Type -> recordTypeRef(arg)
                                is Handle -> {
                                    if (arg.tag in Opcodes.H_GETFIELD..Opcodes.H_PUTSTATIC) {
                                        recordFieldAccess(arg.owner, arg.name, arg.desc)
                                    } else {
                                        recordMethodAccess(arg.owner, arg.name, arg.desc)
                                    }
                                }
                            }
                        }
                    }

                    override fun visitLdcInsn(value: Any?) {
                        if (value is Type) {
                            recordTypeRef(value)
                        }
                    }

                    override fun visitMultiANewArrayInsn(descriptor: String?, numDimensions: Int) {
                        recordDescriptorRef(descriptor)
                    }

                    override fun visitTryCatchBlock(
                        start: Label?,
                        end: Label?,
                        handler: Label?,
                        type: String?
                    ) {
                        recordClassRef(type)
                    }
                }
            }
        }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
    }

    private fun inspectEnclosingClass(
        inputStream: InputStream,
        movedInnerClasses: Set<String>,
        fieldsToMakePublic: MutableSet<MemberKey>,
        methodsToMakePublic: MutableSet<MemberKey>
    ) {
        ClassReader(inputStream).accept(object : ClassVisitor(Opcodes.ASM9) {
            override fun visitMethod(
                access: Int,
                name: String?,
                descriptor: String?,
                signature: String?,
                exceptions: Array<out String>?
            ): MethodVisitor {
                return object : MethodVisitor(Opcodes.ASM9) {
                    override fun visitFieldInsn(
                        opcode: Int,
                        owner: String?,
                        name: String?,
                        descriptor: String?
                    ) {
                        if (owner != null
                            && name != null
                            && descriptor != null
                            && movedInnerClasses.contains(owner)
                        ) {
                            fieldsToMakePublic.add(MemberKey(owner, name, descriptor))
                        }
                    }

                    override fun visitMethodInsn(
                        opcode: Int,
                        owner: String?,
                        name: String?,
                        descriptor: String?,
                        isInterface: Boolean
                    ) {
                        if (owner != null
                            && name != null
                            && descriptor != null
                            && movedInnerClasses.contains(owner)
                        ) {
                            methodsToMakePublic.add(MemberKey(owner, name, descriptor))
                        }
                    }
                }
            }
        }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
    }
}
