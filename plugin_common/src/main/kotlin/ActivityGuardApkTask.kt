package com.kotlin

import com.android.build.api.artifact.ArtifactTransformationRequest
import com.android.build.api.variant.BuiltArtifact
import com.android.build.gradle.internal.LoggerWrapper
import com.android.build.gradle.internal.services.Aapt2DaemonServiceKey
import com.android.build.gradle.internal.services.Aapt2Input
import com.android.build.gradle.internal.services.getAaptDaemon
import com.android.build.gradle.internal.services.registerAaptService
import com.android.build.gradle.internal.tasks.BaseTask
import com.android.builder.internal.aapt.AaptConvertConfig
import com.kotlin.handle.HandleApkResFile
import com.kotlin.handle.HandleApkResFile.obfuscatorRes
import com.kotlin.model.ClassInfo
import org.gradle.api.file.Directory
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.logging.Logging
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import java.io.File
import java.io.Serializable
import javax.inject.Inject

/**
 * Created by DengLongFei
 * 2024/12/27
 */

 abstract class ActivityGuardApkTask : BaseTask() {

    @get:Input
    abstract val classMapping: MapProperty<String, String>

    @get:OutputDirectory
    abstract val temDirectory: DirectoryProperty

    @get:Nested
    abstract val aapt2: Aapt2Input

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val inputProcessedRes: DirectoryProperty

    @get:OutputDirectory
    abstract val outputProcessedRes: DirectoryProperty

    @get:Input
    @get:Optional
    abstract val protoFormat: Property<Boolean>

    @get:Internal
    abstract val transformationRequest: Property<ArtifactTransformationRequest<ActivityGuardApkTask>>

    @TaskAction
    fun taskAction() {
        val useProtoFormat = protoFormat.getOrElse(false)
        println(
            "activityGuard:ActivityGuardApkTask(proto=$useProtoFormat)----" + inputProcessedRes.get().asFile.absolutePath +
                    " \nout " + outputProcessedRes.get().asFile.absolutePath
        )
        transformationRequest.get().submit(
            this,
            workerExecutor.noIsolation(),
            WorkItem::class.java
        ) { builtArtifact: BuiltArtifact, outputLocation: Directory, param: WorkItemParameters ->
            val inputFile = File(builtArtifact.outputFile)
            param.classMapping.set(classMapping.get())
            param.protoFormat.set(useProtoFormat)
            if (!useProtoFormat) {
                param.aapt2ServiceKey.set(aapt2.registerAaptService())
            }
            param.inputApkFile.set(inputFile)
            param.outputApkFile.set(File(outputLocation.asFile, inputFile.name))
            param.temProtoFile.set(File(temDirectory.get().asFile, inputFile.name))
            param.outputApkFile.get().asFile
        }
    }
}

interface WorkItemParameters : WorkParameters, Serializable {
    val inputApkFile: RegularFileProperty
    val outputApkFile: RegularFileProperty
    val temProtoFile: RegularFileProperty
    val aapt2ServiceKey: Property<Aapt2DaemonServiceKey>
    val classMapping: MapProperty<String, String>
    val protoFormat: Property<Boolean>
}


abstract class WorkItem @Inject constructor() :
    WorkAction<WorkItemParameters> {
    private val logger = Logging.getLogger(ActivityGuardApkTask::class.java)
    override fun execute() {
        val outputApkFile = parameters.outputApkFile.get()
        val inputApkFile = parameters.inputApkFile.get()
        val temProtoFile = parameters.temProtoFile.get()
        val classMapping = parameters.classMapping.get()
        outputApkFile.asFile.delete()

        if (parameters.protoFormat.getOrElse(false)) {
            temProtoFile.asFile.parentFile?.mkdirs()
            inputApkFile.asFile.copyTo(temProtoFile.asFile, overwrite = true)
            obfuscatorRes(temProtoFile.asFile, classMapping.mapValues {
                ClassInfo(it.value, true)
            })
            temProtoFile.asFile.copyTo(outputApkFile.asFile, overwrite = true)
            return
        }

        inputApkFile.asFile.copyTo(outputApkFile.asFile)
        val aapt2ServiceKey = parameters.aapt2ServiceKey.get()
        //apk to bundle
        getAaptDaemon(aapt2ServiceKey).use {
            it.convert(
                AaptConvertConfig(
                    inputFile = inputApkFile.asFile,
                    outputFile = temProtoFile.asFile,
                    convertToProtos = true
                ), LoggerWrapper(logger)
            )
        }
        //修改bundle
        obfuscatorRes(temProtoFile.asFile, classMapping.mapValues {
            ClassInfo(it.value, true)
        })
        //bundle to apk
        getAaptDaemon(aapt2ServiceKey).use {
            it.convert(
                AaptConvertConfig(
                    inputFile = temProtoFile.asFile,
                    outputFile = outputApkFile.asFile,
                    convertToProtos = false
                ),
                LoggerWrapper(logger)
            )
        }
    }
}
