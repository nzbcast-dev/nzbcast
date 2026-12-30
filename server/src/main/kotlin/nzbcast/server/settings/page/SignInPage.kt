package nzbcast.server.settings.page

import io.ktor.http.Cookie
import io.ktor.http.HttpStatusCode
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.body
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.head
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.label
import kotlinx.html.lang
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.p
import kotlinx.html.passwordInput
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.style
import kotlinx.html.submitInput
import kotlinx.html.textInput
import kotlinx.html.title
import kotlinx.html.unsafe
import nzbcast.server.access.Access
import nzbcast.server.access.SESSION_COOKIE
import nzbcast.server.access.refuseCrossSite
import nzbcast.server.settings.ROUTE_SETTINGS

internal const val ROUTE_SIGNIN = "/signin"
private const val COOKIE_SAME_SITE = "SameSite"
private const val COOKIE_SAME_SITE_STRICT = "Strict"
private const val ROOT_PATH = "/"

/**
 * A sign-in form for the server's own pages, so a password manager can fill it. A right password gets a cookie
 * holding the same token apps get, which lasts until the password changes; any user name is accepted.
 */
class SignInRoutes(private val access: Access) {
    fun mount(route: Route) = with(route) {
        get(ROUTE_SIGNIN) {
            call.respondHtml {
                signInPage(
                    then = localPath(call.request.queryParameters[THEN]),
                    wrong = false,
                )
            }
        }
        post(ROUTE_SIGNIN) {
            if (call.refuseCrossSite()) return@post
            val form = call.receiveParameters()
            val then = localPath(form[THEN])
            val token = access.signIn(form[PASSWORD].orEmpty())
            if (token == null) {
                return@post call.respondHtml(HttpStatusCode.Unauthorized) {
                    signInPage(
                        then = then,
                        wrong = true,
                    )
                }
            }
            // ponytail: not Secure, since most installs are plain HTTP on the LAN; add it when HTTPS is the default.
            call.response.cookies.append(
                Cookie(
                    name = SESSION_COOKIE,
                    value = token,
                    maxAge = TEN_YEARS_IN_SECONDS,
                    path = ROOT_PATH,
                    httpOnly = true,
                    extensions = mapOf(COOKIE_SAME_SITE to COOKIE_SAME_SITE_STRICT),
                ),
            )
            call.respondRedirect(then)
        }
    }
}

/** The query parameter carrying the page to return to after signing in. */
const val THEN = "then"

private const val PASSWORD = "password"

private const val TEN_YEARS_IN_SECONDS = 10 * 365 * 24 * 60 * 60

/** [path] when it is a page on this server; the settings page otherwise, so a link can't send you to another site. */
private fun localPath(path: String?): String =
    path?.takeIf { it.startsWith("/") && !it.startsWith("//") && !it.startsWith("/\\") } ?: ROUTE_SETTINGS

private fun HTML.signInPage(
    then: String,
    wrong: Boolean,
) {
    lang = SettingsHtml.Doc.LANG_EN
    head {
        meta(charset = SettingsHtml.Doc.CHARSET_UTF8)
        meta(
            name = SettingsHtml.Doc.META_VIEWPORT,
            content = SettingsHtml.Doc.VIEWPORT_CONTENT,
        )
        title("Sign in to NzbCast")
        style { unsafe { raw(SETTINGS_STYLE) } }
    }
    body {
        main(SettingsHtml.Css.SIGNIN_SHELL) {
            form(
                action = ROUTE_SIGNIN,
                method = FormMethod.post,
            ) {
                hiddenInput(name = THEN) { value = then }
                section(SettingsHtml.Css.SETTINGS_CARD) {
                    div(SettingsHtml.Css.SECTION_HEAD) {
                        div {
                            h1 { +"Sign in to NzbCast" }
                            p(SettingsHtml.Css.MUTED) { +"Any user name works; only the password is checked." }
                        }
                    }
                    div(SettingsHtml.Css.FIELDS) {
                        label {
                            htmlFor = SettingsHtml.Doc.FIELD_USERNAME
                            span(SettingsHtml.Css.LABEL) { +"User name" }
                            textInput(name = SettingsHtml.Doc.FIELD_USERNAME) {
                                id = SettingsHtml.Doc.FIELD_USERNAME
                                value = SettingsHtml.Doc.DEFAULT_USERNAME
                                attributes[SettingsHtml.Attr.AUTOCOMPLETE] = SettingsHtml.Attr.AUTOCOMPLETE_USERNAME
                            }
                        }
                        label(classes = if (wrong) SettingsHtml.Css.FIELD_INVALID else null) {
                            htmlFor = PASSWORD
                            span(SettingsHtml.Css.LABEL) { +"Password" }
                            passwordInput(name = PASSWORD) {
                                id = PASSWORD
                                attributes[SettingsHtml.Attr.AUTOCOMPLETE] =
                                    SettingsHtml.Attr.AUTOCOMPLETE_CURRENT_PASSWORD
                                attributes[SettingsHtml.Attr.AUTOFOCUS] = SettingsHtml.Attr.AUTOFOCUS
                                if (wrong) {
                                    attributes[SettingsHtml.Attr.ARIA_INVALID] = SettingsHtml.Doc.BOOL_TRUE
                                    attributes[SettingsHtml.Attr.ARIA_DESCRIBEDBY] = SettingsHtml.Id.errorFor(PASSWORD)
                                }
                                required = true
                            }
                            if (wrong) {
                                span(SettingsHtml.Css.FIELD_ERROR) {
                                    id = SettingsHtml.Id.errorFor(PASSWORD)
                                    +"Wrong password."
                                }
                            }
                        }
                    }
                    div(SettingsHtml.Css.SIGNIN_ACTIONS) {
                        submitInput { value = "Sign in" }
                    }
                }
            }
        }
    }
}
