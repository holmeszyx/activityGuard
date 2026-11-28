package com.kotlin.asm

import com.kotlin.handle.CrossPackageAccessPlan
import com.kotlin.handle.MemberKey
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.Handle
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.MethodRemapper
import org.objectweb.asm.commons.Remapper
import util.getClassDirAndName

/**
 * Created by DengLongFei
 * 2025/07/07
 */
internal class MyClassRemapper(
    classVisitor: ClassVisitor,
    remapper: Remapper,
    private val accessPlan: CrossPackageAccessPlan = CrossPackageAccessPlan()
) : ClassRemapper(classVisitor, remapper) {
    private var currentClassName: String? = null
    private var currentSuperName: String? = null
    private var isFlattenedInnerClass = false
    private var isMembersOwnerToPublicize = false

    override fun visit(
        version: Int,
        access: Int,
        name: String?,
        signature: String?,
        superName: String?,
        interfaces: Array<out String>?
    ) {
        currentClassName = name
        currentSuperName = superName
        isFlattenedInnerClass = isFlattened(name)
        isMembersOwnerToPublicize = name != null && accessPlan.membersOwnerToPublicize.contains(name)
        val adjustedAccess = if (name != null && accessPlan.classesToMakePublic.contains(name)) {
            toPublicAccess(access)
        } else {
            access
        }
        super.visit(version, adjustedAccess, name, signature, superName, interfaces)
    }

    override fun visitField(
        access: Int,
        name: String?,
        descriptor: String?,
        signature: String?,
        value: Any?
    ): FieldVisitor? {
        val owner = currentClassName
        val shouldWiden = (isMembersOwnerToPublicize && (access and Opcodes.ACC_PRIVATE) == 0)
                || (owner != null
                && name != null
                && descriptor != null
                && accessPlan.fieldsToMakePublic.contains(MemberKey(owner, name, descriptor)))
        val adjustedAccess = if (shouldWiden) {
            toPublicAccess(access)
        } else {
            access
        }
        return super.visitField(adjustedAccess, name, descriptor, signature, value)
    }

    override fun visitMethod(
        access: Int,
        name: String?,
        descriptor: String?,
        signature: String?,
        exceptions: Array<out String>?
    ): MethodVisitor? {
        val owner = currentClassName
        val shouldWiden = name != "<clinit>" && (
                (isMembersOwnerToPublicize && (name == "<init>" || (access and Opcodes.ACC_PRIVATE) == 0))
                        || (owner != null
                        && name != null
                        && descriptor != null
                        && accessPlan.methodsToMakePublic.contains(MemberKey(owner, name, descriptor)))
                )
        val adjustedAccess = if (shouldWiden) {
            toPublicAccess(access)
        } else {
            access
        }
        return super.visitMethod(adjustedAccess, name, descriptor, signature, exceptions)
    }

    override fun createMethodRemapper(methodVisitor: MethodVisitor): MethodVisitor {
        if (accessPlan.methodsToMakePublic.isEmpty()) {
            return super.createMethodRemapper(methodVisitor)
        }
        val selfClass = currentClassName
        val superClass = currentSuperName
        return object : MethodRemapper(api, methodVisitor, remapper) {
            override fun visitMethodInsn(
                opcodeAndSource: Int,
                owner: String?,
                name: String?,
                descriptor: String?,
                isInterface: Boolean
            ) {
                val adjustedOpcode = if (opcodeAndSource == Opcodes.INVOKESPECIAL
                    && owner != null
                    && name != null
                    && descriptor != null
                    && name != "<init>"
                    && owner != selfClass
                    && owner != superClass
                    && accessPlan.methodsToMakePublic.contains(MemberKey(owner, name, descriptor))
                ) {
                    if (isInterface) {
                        Opcodes.INVOKEINTERFACE
                    } else {
                        Opcodes.INVOKEVIRTUAL
                    }
                } else {
                    opcodeAndSource
                }
                super.visitMethodInsn(adjustedOpcode, owner, name, descriptor, isInterface)
            }

            override fun visitInvokeDynamicInsn(
                name: String?,
                descriptor: String?,
                bootstrapMethodHandle: Handle?,
                vararg bootstrapMethodArguments: Any?
            ) {
                val adjustedArgs = bootstrapMethodArguments.map { arg ->
                    if (arg is Handle
                        && arg.tag == Opcodes.H_INVOKESPECIAL
                        && arg.name != "<init>"
                        && arg.owner != selfClass
                        && arg.owner != superClass
                        && accessPlan.methodsToMakePublic.contains(MemberKey(arg.owner, arg.name, arg.desc))
                    ) {
                        val newTag = if (arg.isInterface) {
                            Opcodes.H_INVOKEINTERFACE
                        } else {
                            Opcodes.H_INVOKEVIRTUAL
                        }
                        Handle(newTag, arg.owner, arg.name, arg.desc, arg.isInterface)
                    } else {
                        arg
                    }
                }.toTypedArray()
                super.visitInvokeDynamicInsn(name, descriptor, bootstrapMethodHandle, *adjustedArgs)
            }
        }
    }

    override fun visitOuterClass(owner: String?, name: String?, descriptor: String?) {
        if (isFlattenedInnerClass) {
            return
        }
        super.visitOuterClass(owner, name, descriptor)
    }

    override fun visitInnerClass(
        name: String?,
        outerName: String?,
        innerName: String?,
        access: Int
    ) {
        if (isFlattened(name)) {
            return
        }
        super.visitInnerClass(name, outerName, innerName, access)
    }

    override fun visitNestHost(nestHost: String?) {
        if (nestHost != null && isCrossPackage(currentClassName, nestHost)) {
            return
        }
        super.visitNestHost(nestHost)
    }

    override fun visitNestMember(nestMember: String?) {
        if (nestMember != null && isCrossPackage(currentClassName, nestMember)) {
            return
        }
        super.visitNestMember(nestMember)
    }

    override fun visitSource(source: String?, debug: String?) {
        super.visitSource(null, debug)
    }

    private fun isFlattened(name: String?): Boolean {
        if (name == null || !name.contains("$")) {
            return false
        }
        val mapped = remapper.map(name)
        return mapped != null && !mapped.contains("$")
    }

    private fun isCrossPackage(classA: String?, classB: String?): Boolean {
        if (classA == null || classB == null) {
            return false
        }
        val mappedA = remapper.map(classA) ?: classA
        val mappedB = remapper.map(classB) ?: classB
        return getClassDirAndName(mappedA, "/").first != getClassDirAndName(mappedB, "/").first
    }

    private fun toPublicAccess(access: Int): Int {
        return (access and (Opcodes.ACC_PRIVATE or Opcodes.ACC_PROTECTED).inv()) or Opcodes.ACC_PUBLIC
    }
}
