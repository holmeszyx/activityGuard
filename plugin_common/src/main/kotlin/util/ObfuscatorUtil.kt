package util

import com.kotlin.model.ClassInfo

/**
 * Created by DengLongFei
 * 2024/12/16
 */
class ObfuscatorUtil(
    private val split: String,//类名分隔符
    private val classNameCharPool: String, //类名字符
    private val dirNameCharPool: String, //包名字符
    private val changePackageList: HashSet<String> = hashSetOf(),// 需要修改包名
) {

    private val packagePattern by lazy {
        changePackageList.toPatterns()
    }

    // 目录 和 混淆后目录
    var dirMapping = LinkedHashMap<String, String>()
        private set

    // 存在的混淆目录名称
    private var dirValueSet = hashSetOf<String>()

    // 匿名类等强制混淆包名时的目录缓存，避免污染未开启包名混淆的 dirMapping
    private val obfuscatedPackageForDir = LinkedHashMap<String, String>()

    // 原目录名称为key  对应下的类名和混淆（不包含目录的
    private val dirAndClassList = LinkedHashMap<String, LinkedHashMap<String, String>>()

    private val usedClassNamesByTargetDir = LinkedHashMap<String, HashSet<String>>()

    private val existingClassNames = hashSetOf<String>()

    fun addExistingClassNames(classNames: Collection<String>) {
        existingClassNames.addAll(classNames)
    }

    /**
     * xml 获取混淆类名使用
     */
    fun initMap(
        classMapping: LinkedHashMap<String, ClassInfo>,
        dirMapping: LinkedHashMap<String, String>
    ) {
        this.dirMapping = dirMapping
        dirValueSet = dirMapping.values.toHashSet()
        classMapping.forEach {
            val (dir, name) = getObfClassDirAndName(it.key)
            val (obfuscatorDir, obfuscatorName) = getObfClassDirAndName(it.value.obfuscatorClassName)
            dirAndClassList.getOrPut(dir) { LinkedHashMap() }[name] = obfuscatorName
            usedClassNamesByTargetDir.getOrPut(obfuscatorDir) { hashSetOf() }.add(obfuscatorName)
            if (!it.key.contains("$")) {
                dirMapping[dir] = obfuscatorDir
                dirValueSet.add(obfuscatorDir)
            } else if (obfuscatorDir.isNotEmpty() && obfuscatorDir != dir) {
                obfuscatedPackageForDir.putIfAbsent(dir, obfuscatorDir)
                dirValueSet.add(obfuscatorDir)
            }
        }
    }

    /**
     * 其他类
     */
    fun initMap(
        classMapping: LinkedHashMap<String, String>
    ) {
        classMapping.forEach {
            val (dir, name) = getObfClassDirAndName(it.key)
            val (obfuscatorDir, obfuscatorName) = getObfClassDirAndName(it.value)
            dirAndClassList.getOrPut(dir) { LinkedHashMap() }[name] = obfuscatorName
            usedClassNamesByTargetDir.getOrPut(obfuscatorDir) { hashSetOf() }.add(obfuscatorName)
            if (!it.key.contains("$")) {
                dirMapping[dir] = obfuscatorDir
                dirValueSet.add(obfuscatorDir)
            } else if (obfuscatorDir.isNotEmpty() && obfuscatorDir != dir) {
                obfuscatedPackageForDir.putIfAbsent(dir, obfuscatorDir)
                dirValueSet.add(obfuscatorDir)
            }
        }
    }

    /**
     *  com.activityGuard.a to a.b
     */
    fun getObfuscatedClassName(
        originalName: String,
        forceObfuscatePackage: Boolean = false
    ): String {
        val (dir, name) = getObfClassDirAndName(originalName)
        if (dir.isEmpty() && !forceObfuscatePackage) {
            return name
        }
        val newDir = if (forceObfuscatePackage) {
            getOrGenerateObfuscatedDir(dir)
        } else {
            dirMapping[dir] ?: let {
                val tem = generateDirName(dir, originalName)
                addDirMappingItem(dir, tem)
                tem
            }
        }
        val newName = generateClassName(dir, newDir, name)
        dirAndClassList.getOrPut(dir) { linkedMapOf() }[name] = newName
        return if (newDir.isNotEmpty()) {
            "$newDir$split$newName"
        } else {
            newName
        }
    }

    /**
     * 获取目录和类名
     */
    private fun getObfClassDirAndName(name: String): Pair<String, String> {
        return getClassDirAndName(name, split)
    }

    private var dirOffset = 0

    private fun getOrGenerateObfuscatedDir(dir: String): String {
        val existingMappedDir = dirMapping[dir]
        if (!existingMappedDir.isNullOrEmpty() && existingMappedDir != dir) {
            return existingMappedDir
        }
        val cachedObfDir = obfuscatedPackageForDir[dir]
        if (!cachedObfDir.isNullOrEmpty()) {
            return cachedObfDir
        }
        val newDir = getDirName(excludedDir = dir)
        obfuscatedPackageForDir[dir] = newDir
        dirValueSet.add(newDir)
        return newDir
    }

    private fun generateDirName(dir: String, originalName: String): String {
        // 满足规则 修改包名
        if (inRegex(packagePattern, originalName)) {
            return getDirName(excludedDir = dir)
        }
        return dir
    }

    private fun getDirName(excludedDir: String? = null): String {
        while (true) {
            val dirName = generateName(
                dirMapping.size + dirOffset,
                minLength = 2,
                charset = dirNameCharPool
            )
            //存在混淆相同的名称
            if (dirValueSet.contains(dirName)
                || dirName == excludedDir
                || javaKeywords.contains(dirName)
            ) {
                dirOffset++
            } else {
                return dirName
            }
        }
    }

    private fun generateClassName(dir: String, targetDir: String, name: String): String {
        val nameMap = dirAndClassList.getOrPut(dir) { linkedMapOf() }
        val obName = nameMap[name]
        if (obName != null) {
            return obName
        }
        val usedNames = usedClassNamesByTargetDir.getOrPut(targetDir) { hashSetOf() }
        var counter = maxOf(nameMap.size, usedNames.size)
        while (true) {
            val candidate = generateName(counter, minLength = 1, charset = classNameCharPool)
            val fullCandidate = if (targetDir.isNotEmpty()) {
                "$targetDir$split$candidate"
            } else {
                candidate
            }
            if (!usedNames.contains(candidate) && !existingClassNames.contains(fullCandidate)) {
                usedNames.add(candidate)
                return candidate
            }
            counter++
        }
    }

    private fun addDirMappingItem(dir: String, tem: String) {
        dirMapping[dir] = tem
        dirValueSet.add(tem)
        dirAndClassList.getOrPut(dir) { linkedMapOf() }
    }

    private fun generateName(counter: Int, minLength: Int, charset: String): String {
        val sb = StringBuilder()
        var value = counter
        value += (minLength - 1) * charset.length

        val firstCharIndex = value % charset.length
        val char = charset[firstCharIndex]
        if (char.isJavaIdentifierStart()) {
            sb.append(char)
        } else {
            sb.append("c_$char")
        }
        value /= charset.length
        while (value > 0) {
            val charIndex = value % charset.length
            sb.append(charset[charIndex])
            value /= charset.length
        }
        return sb.toString()
    }

    companion object {
        private val javaKeywords = setOf(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char",
            "class", "const", "continue", "default", "do", "double", "else", "enum",
            "extends", "final", "finally", "float", "for", "goto", "if", "implements",
            "import", "instanceof", "int", "interface", "long", "native", "new", "package",
            "private", "protected", "public", "return", "short", "static", "strictfp",
            "super", "switch", "synchronized", "this", "throw", "throws", "transient",
            "try", "void", "volatile", "while", "true", "false", "null"
        )
    }
}
