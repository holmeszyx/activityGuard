package com.kotlin

import com.kotlin.handle.HandleAaptProguardFile
import com.kotlin.handle.HandleBundleResFile
import com.kotlin.model.ActivityGuardExtension
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

/**
 * Created by DengLongFei
 * 2024/12/27
 */
abstract class ActivityGuardBundleTask : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val bundleResFiles: RegularFileProperty

    @get:OutputFile
    @get:Optional
    abstract val outputBundleResFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val aaptProguardFile: RegularFileProperty

    @get:OutputFile
    @get:Optional
    abstract val outputAaptProguardFile: RegularFileProperty

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @get:InputFiles
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mappingInputFiles: ConfigurableFileCollection

    @get:Input
    @get:Optional
    abstract val whiteClassList: SetProperty<String>

    @get:Input
    @get:Optional
    abstract val changePackageList: SetProperty<String>

    @get:Input
    @get:Optional
    abstract val classNameCharPool: Property<String>

    @get:Input
    @get:Optional
    abstract val dirNameCharPool: Property<String>

    private val actGuard: ActivityGuardExtension by lazy {
        project.extensions.getByType(ActivityGuardExtension::class.java)
    }

    @TaskAction
    fun taskAction() {
        val outFile = outputFile.get().asFile.also {
            it.parentFile?.mkdirs()
            it.createNewFile()
        }
        val taskDir = File(outFile.parentFile.absolutePath)

        val inputProguardFile = aaptProguardFile.get().asFile
        val targetProguardFile = outputAaptProguardFile.orNull?.asFile ?: inputProguardFile
        val inputBundleResFile = bundleResFiles.get().asFile
        val targetBundleResFile = outputBundleResFile.orNull?.asFile ?: inputBundleResFile

        //aaptProguardFile文件处理
        val handleAaptProguardFile = HandleAaptProguardFile(
            project = project,
            proguardFile = inputProguardFile,
            dirFile = taskDir,
            actGuard = actGuard,
            outputProguardFile = targetProguardFile
        )
        //生成混淆类名
        val (classMapping, dirMapping) = handleAaptProguardFile.getClassMapping()

        //bundleResFiles处理
        val handleBundleResFile = HandleBundleResFile(
            bundleResFile = inputBundleResFile,
            dirFile = taskDir,
            outputBundleResFile = targetBundleResFile
        )
        handleBundleResFile.obfuscatorRes(classMapping)

        //替换aaptProguardFile
        handleAaptProguardFile.replaceProguardFile(classMapping, dirMapping)
    }
}
