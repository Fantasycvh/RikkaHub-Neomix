package app.androidrik.common.i18n

import android.app.Service
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Bundle
import android.view.Display
import androidx.annotation.RequiresApi

/** Implemented by the host Application; libraries do not depend on the app's language-pack runtime. */
interface LocalizedResourcesProvider {
    fun localizeResources(base: Resources): Resources
}

/** Keep resource lookup dynamic so existing contexts also observe pack updates and removal. */
fun Context.withLocalizedResources(
    provider: LocalizedResourcesProvider? = applicationContext as? LocalizedResourcesProvider,
): Context = when {
    provider == null || this is LocalizedContext -> this
    else -> LocalizedContext(this, provider)
}

private class LocalizedContext(
    base: Context,
    private val provider: LocalizedResourcesProvider,
) : ContextWrapper(base) {
    override fun getResources(): Resources = provider.localizeResources(baseContext.resources)

    override fun createConfigurationContext(overrideConfiguration: Configuration): Context =
        baseContext.createConfigurationContext(overrideConfiguration).withLocalizedResources(provider)

    override fun createDisplayContext(display: Display): Context =
        baseContext.createDisplayContext(display).withLocalizedResources(provider)

    @RequiresApi(30)
    override fun createWindowContext(type: Int, options: Bundle?): Context =
        baseContext.createWindowContext(type, options).withLocalizedResources(provider)

    @RequiresApi(31)
    override fun createWindowContext(display: Display, type: Int, options: Bundle?): Context =
        baseContext.createWindowContext(display, type, options).withLocalizedResources(provider)

    @RequiresApi(30)
    override fun createAttributionContext(attributionTag: String?): Context =
        baseContext.createAttributionContext(attributionTag).withLocalizedResources(provider)
}

/** Services receive their own ContextImpl; wrapping the Application alone does not cover them. */
abstract class LocalizedService : Service() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withLocalizedResources())
    }
}
