import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.InstrumentationParameters
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Label
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

/**
 * 剪贴板读取被系统拒绝时，Compose 自己的粘贴可用性判断不兜底，直接崩在输入框上。
 *
 * 复现（Redmi 23076RA4BC / Android 15）：`appops set --uid <pkg> READ_CLIPBOARD deny` 后，
 * `ClipboardManager.getPrimaryClipDescription()` / `hasPrimaryClip()` 抛 `SecurityException`。
 * 两条崩路都不经过 App 代码：
 *  1. 长按输入框 → `ClipboardPasteState.update()` → `hasPrimaryClip()`；
 *  2. 无障碍节点预取 → `AndroidComposeViewAccessibilityDelegateCompat.populateAccessibilityNodeInfoProperties`
 *     → `AndroidClipboardManager.hasText()` → `getPrimaryClipDescription()`。
 *
 * 这两处在库内，应用层 try/catch 兜不住，只能在打包阶段把 `SecurityException` 降级成
 * “剪贴板里没有文本”。目标方法一个都不能少：库升级后补丁若静默失效，比崩溃更难查，所以
 * 找不到方法就让构建失败。
 */
abstract class ClipboardReadGuard : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun isInstrumentable(classData: ClassData): Boolean {
        // 依赖包的类名可能是内部名（`/` 分隔），两种写法都要命中。
        return classData.className.replace('/', '.') in GUARDED_METHODS
    }

    override fun createClassVisitor(
        classContext: ClassContext,
        nextClassVisitor: ClassVisitor,
    ): ClassVisitor = GuardClassVisitor(nextClassVisitor)
}

/** 被拒时的降级返回值。 */
private enum class Fallback {
    /** `false`：当作剪贴板里没有可粘贴的文本。 */
    FALSE,

    /** `null`：当作读不到内容。 */
    NULL,

    /** `Unit.INSTANCE`：挂起函数正常结束。 */
    UNIT,
}

private data class GuardedMethod(
    val name: String,
    val descriptor: String,
    val fallback: Fallback,
)

/**
 * 只覆盖真正会触发原生读取的方法；写入（`setText` / `setClip` / `setClipEntry`）实测被拒时不抛，
 * 不做处理。`getClip()` 是 `Clipboard.getClipEntry()` 的唯一实现路径，兜住它就兜住了粘贴内容读取。
 */
private val GUARDED_METHODS: Map<String, List<GuardedMethod>> = mapOf(
    "androidx.compose.ui.platform.AndroidClipboardManager" to listOf(
        GuardedMethod("hasText", "()Z", Fallback.FALSE),
        GuardedMethod("getText", "()Landroidx/compose/ui/text/AnnotatedString;", Fallback.NULL),
        GuardedMethod("getClip", "()Landroidx/compose/ui/platform/ClipEntry;", Fallback.NULL),
    ),
    "androidx.compose.foundation.internal.ClipboardUtils" to listOf(
        GuardedMethod("hasText", "(Landroidx/compose/ui/platform/Clipboard;)Z", Fallback.FALSE),
    ),
    "androidx.compose.foundation.text.input.internal.selection.ClipboardPasteState" to listOf(
        GuardedMethod("update", "(Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", Fallback.UNIT),
    ),
)

private const val SECURITY_EXCEPTION = "java/lang/SecurityException"

private class GuardClassVisitor(nextClassVisitor: ClassVisitor) :
    ClassVisitor(Opcodes.ASM9, nextClassVisitor) {

    private var className: String? = null
    private val guarded = mutableSetOf<Pair<String, String>>()

    override fun visit(
        version: Int,
        access: Int,
        name: String,
        signature: String?,
        superName: String?,
        interfaces: Array<out String>?,
    ) {
        className = name.replace('/', '.')
        super.visit(version, access, name, signature, superName, interfaces)
    }

    override fun visitMethod(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        exceptions: Array<out String>?,
    ): MethodVisitor? {
        val method = super.visitMethod(access, name, descriptor, signature, exceptions)
            ?: return null
        val target = GUARDED_METHODS[className]
            ?.firstOrNull { it.name == name && it.descriptor == descriptor }
            ?: return method
        // static 也能直接套 try/catch（`ClipboardUtils.hasText` 就是 static），abstract/native 没有方法体才会失效。
        require(access and (Opcodes.ACC_ABSTRACT or Opcodes.ACC_NATIVE) == 0) {
            "剪贴板兜底目标方法形态变了：${className}.${name}${descriptor}"
        }
        guarded += name to descriptor
        return GuardMethodVisitor(method, target.fallback)
    }

    override fun visitEnd() {
        val missing = GUARDED_METHODS[className].orEmpty()
            .filterNot { (it.name to it.descriptor) in guarded }
        if (missing.isNotEmpty()) {
            throw IllegalStateException(
                "剪贴板读取兜底补丁失效：$className 缺少 " +
                    missing.joinToString { "${it.name}${it.descriptor}" } +
                    "。Compose 版本变化后请重新确认读取入口，不要放行构建。"
            )
        }
        super.visitEnd()
    }
}

/** 给整个方法体套一层 `catch (SecurityException) → 降级返回值`。 */
private class GuardMethodVisitor(
    methodVisitor: MethodVisitor,
    private val fallback: Fallback,
) : MethodVisitor(Opcodes.ASM9, methodVisitor) {

    private val start = Label()
    private val end = Label()
    private val handler = Label()

    override fun visitCode() {
        super.visitCode()
        super.visitTryCatchBlock(start, end, handler, SECURITY_EXCEPTION)
        super.visitLabel(start)
    }

    override fun visitMaxs(maxStack: Int, maxLocals: Int) {
        super.visitLabel(end)
        super.visitLabel(handler)
        super.visitInsn(Opcodes.POP)
        when (fallback) {
            Fallback.FALSE -> {
                super.visitInsn(Opcodes.ICONST_0)
                super.visitInsn(Opcodes.IRETURN)
            }

            Fallback.NULL -> {
                super.visitInsn(Opcodes.ACONST_NULL)
                super.visitInsn(Opcodes.ARETURN)
            }

            Fallback.UNIT -> {
                super.visitFieldInsn(Opcodes.GETSTATIC, "kotlin/Unit", "INSTANCE", "Lkotlin/Unit;")
                super.visitInsn(Opcodes.ARETURN)
            }
        }
        super.visitMaxs(maxOf(maxStack, 1), maxLocals)
    }
}
