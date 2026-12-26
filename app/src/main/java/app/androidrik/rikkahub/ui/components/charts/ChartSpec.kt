package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartModel

/**
 * 仅供既有调用点/测试源码兼容的类型别名。
 *
 * 图表的模型、规范化解析与校验已统一迁到纯逻辑层 [ChartModel]；本包不再拥有解析器或第二套数据结构。
 * 新代码直接使用 [ChartModel] 与 [app.androidrik.rikkahub.data.charts.ChartParseResult]。
 */
@Deprecated("Use ChartModel and ChartModel.parse from data.charts instead of the legacy UI alias")
typealias ChartSpec = ChartModel
