package app.androidrik.rikkahub.web.routes

import android.content.Context
import app.androidrik.rikkahub.data.i18n.LANGUAGE_PACK_ID_REGEX
import app.androidrik.rikkahub.data.i18n.LanguagePackRuntime
import io.ktor.http.CacheControl
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class WebLocalePackMetaDto(
    val id: String,
    val locale: String,
    val nativeName: String,
    val versionCode: Int,
    val versionName: String,
)

@Serializable
data class WebLocaleCatalogDto(
    val activePackId: String? = null,
    val packs: List<WebLocalePackMetaDto> = emptyList(),
)

@Serializable
data class WebLocaleBundleDto(
    val id: String,
    val locale: String,
    val nativeName: String,
    val namespaces: Map<String, JsonObject>,
)

/**
 * Unauthenticated read-only endpoints exposing static UI translations from installed external
 * language packs so even the pre-login WebAuthGate can render in the user's chosen pack.
 * Never exposes local file paths, settings, or user data.
 */
fun Route.localeRoutes(context: Context) {
    route("/locales") {
        get {
            val activeId = LanguagePackRuntime.activeSnapshot.value.pack
                ?.takeIf { it.hasWebUi }
                ?.id
            val packs = LanguagePackRuntime.listWebPacks(context).map { pack ->
                WebLocalePackMetaDto(
                    id = pack.id,
                    locale = pack.locale,
                    nativeName = pack.nativeName,
                    versionCode = pack.versionCode,
                    versionName = pack.versionName,
                )
            }
            call.response.header(HttpHeaders.CacheControl, CacheControl.NoCache(null).toString())
            call.respond(WebLocaleCatalogDto(activePackId = activeId, packs = packs))
        }

        get("/{id}") {
            val id = call.parameters["id"].orEmpty()
            if (!LANGUAGE_PACK_ID_REGEX.matches(id)) {
                call.respond(HttpStatusCode.BadRequest)
                return@get
            }
            val meta = LanguagePackRuntime.listWebPacks(context).firstOrNull { it.id == id }
            val namespaces = LanguagePackRuntime.loadWebNamespaces(context, id)
            if (meta == null || namespaces.isNullOrEmpty()) {
                call.respond(HttpStatusCode.NotFound)
                return@get
            }
            call.response.header(HttpHeaders.CacheControl, CacheControl.NoCache(null).toString())
            call.respond(
                WebLocaleBundleDto(
                    id = meta.id,
                    locale = meta.locale,
                    nativeName = meta.nativeName,
                    namespaces = namespaces,
                ),
            )
        }
    }
}
