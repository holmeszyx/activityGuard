package com.kotlin.asm

import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper

/**
 * Created by DengLongFei
 * 2025/07/07
 */
class MyClassRemapper(
    classVisitor: ClassVisitor,
    remapper: Remapper
) : ClassRemapper(classVisitor, remapper) {
    private var isFlattenedInnerClass = false

    override fun visit(
        version: Int,
        access: Int,
        name: String?,
        signature: String?,
        superName: String?,
        interfaces: Array<out String>?
    ) {
        isFlattenedInnerClass = isFlattened(name)
        super.visit(version, access, name, signature, superName, interfaces)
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
}