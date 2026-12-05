import com.android.build.api.instrumentation.FramesComputationMode
import com.android.build.api.instrumentation.InstrumentationScope
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project

/**
 * 给正式包织入剪贴板读取兜底（见 [ClipboardReadGuard]）。
 *
 * 只在 application 模块生效：目标类是 Compose 库内实现，`InstrumentationScope.ALL` 才会覆盖
 * 依赖里的 class；加 try/catch 改变了控制流，必须让 AGP 重算栈帧。
 */
class ClipboardReadGuardPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        project.pluginManager.withPlugin("com.android.application") {
            val components = project.extensions
                .getByType(ApplicationAndroidComponentsExtension::class.java)
            components.onVariants(components.selector().all()) { variant ->
                variant.instrumentation.transformClassesWith(
                    ClipboardReadGuard::class.java,
                    InstrumentationScope.ALL,
                ) {}
                variant.instrumentation.setAsmFramesComputationMode(
                    FramesComputationMode.COMPUTE_FRAMES_FOR_INSTRUMENTED_METHODS,
                )
            }
        }
    }
}
