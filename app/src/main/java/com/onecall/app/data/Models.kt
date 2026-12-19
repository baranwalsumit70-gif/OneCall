package com.onecall.app.data

import com.onecall.app.security.CryptoUtils
import org.json.JSONArray
import org.json.JSONObject

/** The four public client values from the user's own Firebase project (not secrets, but kept out of the repo). */
data class FirebaseConfig(
    val apiKey: String,
    val appId: String,
    val projectId: String,
    val senderId: String,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("k", apiKey).put("a", appId).put("p", projectId).put("s", senderId)

    companion object {
        fun fromJson(o: JSONObject) = FirebaseConfig(
            apiKey = o.getString("k"), appId = o.getString("a"),
            projectId = o.getString("p"), senderId = o.getString("s"),
        )

        /** Reads the google-services.json file downloaded from the Firebase console. */
        fun fromGoogleServicesJson(text: String, packageName: String): FirebaseConfig {
            val root = JSONObject(text)
            val project = root.getJSONObject("project_info")
            val clients = root.getJSONArray("client")
            val client = (0 until clients.length()).map { clients.getJSONObject(it) }.firstOrNull {
                it.getJSONObject("client_info").getJSONObject("android_client_info")
                    .optString("package_name") == packageName
            } ?: throw IllegalArgumentException("No Android app with package $packageName in this file")
            return FirebaseConfig(
                apiKey = client.getJSONArray("api_key").getJSONObject(0).getString("current_key"),
                appId = client.getJSONObject("client_info").getString("mobilesdk_app_id"),
                projectId = project.getString("project_id"),
                senderId = project.getString("project_number"),
            )
        }
    }
}

/** Optional TURN relay. Without one, calls between some mobile networks (symmetric NAT / CGNAT) may not connect. */
data class TurnConfig(val urls: List<String>, val username: String, val credential: String) {
    fun toJson(): JSONObject = JSONObject()
        .put("u", JSONArray(urls)).put("n", username).put("c", credential)

    companion object {
        fun fromJson(o: JSONObject): TurnConfig {
            val arr = o.getJSONArray("u")
            return TurnConfig((0 until arr.length()).map { arr.getString(it) }, o.getString("n"), o.getString("c"))
        }
    }
}

enum class PairStatus { AWAITING, ACTIVE }

data class Pairing(
    val pairId: String,
    val myUid: String,
    val myName: String,
    val partnerUid: String,
    val partnerName: String,
    val partnerKey: String,
    val myKey: String,
    val status: PairStatus,
) {
    val safetyNumber: String get() = CryptoUtils.safetyNumber(myKey, partnerKey)

    fun toJson(): JSONObject = JSONObject()
        .put("pairId", pairId).put("myUid", myUid).put("myName", myName)
        .put("partnerUid", partnerUid).put("partnerName", partnerName)
        .put("partnerKey", partnerKey).put("myKey", myKey).put("status", status.name)

    companion object {
        fun fromJson(o: JSONObject) = Pairing(
            o.getString("pairId"), o.getString("myUid"), o.getString("myName"), o.getString("partnerUid"),
            o.getString("partnerName"), o.getString("partnerKey"), o.getString("myKey"),
            PairStatus.valueOf(o.getString("status")),
        )
    }
}

/** What the inviter's QR code / invitation code carries. The [secret] never goes to the server. */
data class InvitePayload(
    val pairId: String,
    val inviterUid: String,
    val inviterName: String,
    val inviterKey: String,
    val secret: String,
    val firebase: FirebaseConfig,
    val turn: TurnConfig?,
)

object InviteCodec {
    const val PREFIX = "ONECALL1:"

    fun encode(p: InvitePayload): String {
        val o = JSONObject()
            .put("i", p.pairId).put("u", p.inviterUid).put("n", p.inviterName)
            .put("k", p.inviterKey).put("s", p.secret).put("f", p.firebase.toJson())
        p.turn?.let { o.put("t", it.toJson()) }
        return PREFIX + CryptoUtils.b64(o.toString().toByteArray(Charsets.UTF_8))
    }

    fun decode(text: String): InvitePayload? = runCatching {
        val t = text.trim()
        require(t.startsWith(PREFIX))
        val o = JSONObject(String(CryptoUtils.unb64(t.removePrefix(PREFIX)), Charsets.UTF_8))
        InvitePayload(
            pairId = o.getString("i"), inviterUid = o.getString("u"), inviterName = o.getString("n"),
            inviterKey = o.getString("k"), secret = o.getString("s"),
            firebase = FirebaseConfig.fromJson(o.getJSONObject("f")),
            turn = o.optJSONObject("t")?.let(TurnConfig::fromJson),
        ).also {
            require(CryptoUtils.unb64(it.secret).size == 32)
            CryptoUtils.publicKeyFromB64(it.inviterKey)
        }
    }.getOrNull()
}
