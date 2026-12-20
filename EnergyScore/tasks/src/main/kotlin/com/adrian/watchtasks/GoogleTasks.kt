package com.adrian.watchtasks

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.wear.phone.interactions.authentication.CodeChallenge
import androidx.wear.phone.interactions.authentication.CodeVerifier
import androidx.wear.phone.interactions.authentication.OAuthRequest
import androidx.wear.phone.interactions.authentication.OAuthResponse
import androidx.wear.phone.interactions.authentication.RemoteAuthClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class HttpException(val code: Int, val body: String) : IOException("HTTP $code: $body")

/** Google sign-in (on the paired phone) and the Google Tasks REST API, called straight from the watch. */
class GoogleTasks(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("google", Context.MODE_PRIVATE)
    private var accessToken: String? = null

    val signedIn get() = prefs.contains("refresh")

    fun signOut() {
        accessToken = null
        prefs.edit { clear() }
    }

    suspend fun signIn() {
        val verifier = CodeVerifier()
        val request = OAuthRequest.Builder(ctx)
            .setAuthProviderUrl(
                Uri.parse("https://accounts.google.com/o/oauth2/v2/auth").buildUpon()
                    .appendQueryParameter("scope", "https://www.googleapis.com/auth/tasks")
                    .appendQueryParameter("access_type", "offline") // both needed to get a refresh token every time
                    .appendQueryParameter("prompt", "consent")
                    .build()
            )
            .setCodeChallenge(CodeChallenge(verifier))
            .setClientId(BuildConfig.CLIENT_ID)
            .build()
        val client = RemoteAuthClient.create(ctx)
        val code = try {
            askPhone(client, request)
        } finally {
            client.close()
        }
        val tokens = token(
            "grant_type" to "authorization_code",
            "code" to code,
            "code_verifier" to verifier.value,
            "redirect_uri" to request.redirectUrl,
        )
        accessToken = tokens.getString("access_token")
        prefs.edit { putString("refresh", tokens.getString("refresh_token")) }
    }

    private suspend fun askPhone(client: RemoteAuthClient, request: OAuthRequest): String =
        suspendCancellableCoroutine { c ->
            client.sendAuthorizationRequest(request, { it.run() }, object : RemoteAuthClient.Callback() {
                override fun onAuthorizationResponse(request: OAuthRequest, response: OAuthResponse) {
                    val code = response.responseUrl?.getQueryParameter("code")
                    val reason = response.responseUrl?.getQueryParameter("error") ?: "cancelled"
                    if (code != null) c.resume(code) else c.resumeWithException(IOException("Sign-in failed: $reason"))
                }

                override fun onAuthorizationError(request: OAuthRequest, errorCode: Int) = c.resumeWithException(
                    IOException(
                        when (errorCode) {
                            RemoteAuthClient.ERROR_PHONE_UNAVAILABLE -> "Phone not connected"
                            RemoteAuthClient.ERROR_UNSUPPORTED -> "This watch or phone can't open Google sign-in"
                            else -> "Sign-in failed ($errorCode)"
                        }
                    )
                )
            })
        }

    private suspend fun token(vararg params: Pair<String, String>): JSONObject {
        val form = (params.toList() + listOf("client_id" to BuildConfig.CLIENT_ID, "client_secret" to BuildConfig.CLIENT_SECRET))
            .joinToString("&") { (k, v) -> "$k=${Uri.encode(v)}" }
        return JSONObject(http("POST", "https://oauth2.googleapis.com/token", form, "application/x-www-form-urlencoded", null))
    }

    private suspend fun refresh(): String {
        val tokens = try {
            token("grant_type" to "refresh_token", "refresh_token" to prefs.getString("refresh", "")!!)
        } catch (e: HttpException) {
            if ("invalid_grant" in e.body) signOut() // access was revoked or expired: sign in again
            throw e
        }
        return tokens.getString("access_token").also { accessToken = it }
    }

    private suspend fun api(method: String, path: String, body: JSONObject? = null): JSONObject {
        suspend fun call(token: String) =
            http(method, "https://tasks.googleapis.com/tasks/v1/$path", body?.toString(), "application/json", token)

        val text = try {
            call(accessToken ?: refresh())
        } catch (e: HttpException) {
            if (e.code != 401) throw e
            call(refresh()) // access tokens last an hour
        }
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    private suspend fun all(path: String): JSONArray {
        val items = JSONArray()
        var page = ""
        do {
            val r = api("GET", "$path$page")
            r.optJSONArray("items")?.let { a -> for (i in 0 until a.length()) items.put(a.get(i)) }
            val next = r.optString("nextPageToken")
            page = "&pageToken=${Uri.encode(next)}"
        } while (next.isNotEmpty())
        return items
    }

    suspend fun lists(): JSONArray = all("users/@me/lists?maxResults=100")

    suspend fun openTasks(list: String): JSONArray =
        all("lists/${Uri.encode(list)}/tasks?maxResults=100&showCompleted=false")

    suspend fun completedTasks(list: String): JSONArray {
        val since = Instant.now().minus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)
        return all("lists/${Uri.encode(list)}/tasks?maxResults=100&showCompleted=true&showHidden=true&completedMin=$since")
    }

    suspend fun add(list: String, title: String, parent: String?) {
        val under = parent?.let { "?parent=${Uri.encode(it)}" }.orEmpty()
        api("POST", "lists/${Uri.encode(list)}/tasks$under", JSONObject().put("title", title))
    }

    suspend fun patch(list: String, task: String, fields: JSONObject) {
        api("PATCH", "lists/${Uri.encode(list)}/tasks/${Uri.encode(task)}", fields)
    }

    suspend fun delete(list: String, task: String) {
        api("DELETE", "lists/${Uri.encode(list)}/tasks/${Uri.encode(task)}")
    }

    private suspend fun http(method: String, url: String, body: String?, type: String, token: String?): String =
        withContext(Dispatchers.IO) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.requestMethod = method
                c.connectTimeout = 15_000
                c.readTimeout = 15_000
                token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
                if (body != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", type)
                    c.outputStream.use { it.write(body.toByteArray()) }
                }
                val code = c.responseCode
                val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code >= 400) throw HttpException(code, text)
                text
            } finally {
                c.disconnect()
            }
        }
}
