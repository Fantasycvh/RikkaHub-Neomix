package app.androidrik.rikkahub.ui.components.ai

// 会话配置盒的并排动作块（design-chat-config-consolidation.md §五）：
// 动作类条目走两列 tile，开关类（记忆）与路径类（工作区 CWD）仍占整行——
// 三类的东西挤进 150dp 宽只会让标签全部截断。

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 一块动作 tile：图标 + 标题 +（可选）副标题。 */
internal data class ConfigTileSpec(
    val icon: ImageVector,
    val label: String,
    val supporting: String? = null,
    val enabled: Boolean = true,
    val testTag: String? = null,
    val onClick: () -> Unit,
)

@Composable
internal fun ConfigTile(
    spec: ConfigTileSpec,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = spec.onClick,
        enabled = spec.enabled,
        modifier = if (spec.testTag != null) modifier.testTag(spec.testTag) else modifier,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .alpha(if (spec.enabled) 1f else 0.45f)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = spec.label,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                spec.supporting?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * 两列 tile 网格。用 `chunked(2)` + `Row.weight` 而不是 `FlowRow`：后者在 2.2 之前没有稳定的
 * 等分权重，窄屏上第二列会随文案宽窄跳动。
 */
@Composable
internal fun ConfigTileGrid(
    specs: List<ConfigTileSpec>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        specs.chunked(2).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { spec ->
                    ConfigTile(spec = spec, modifier = Modifier.weight(1f))
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
