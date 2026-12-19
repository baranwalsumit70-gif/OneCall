package com.onecall.app

import com.onecall.app.data.FirebaseConfig
import com.onecall.app.data.InviteCodec
import com.onecall.app.data.InvitePayload
import com.onecall.app.data.TurnConfig
import com.onecall.app.security.CryptoUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteCodecTest {
    private val cfg = FirebaseConfig("AIzaTest", "1:123:android:abc", "onecall-test", "123")

    private fun payload(turn: TurnConfig? = TurnConfig(listOf("turn:t.example:3478"), "u", "p")) = InvitePayload(
        pairId = CryptoUtils.randomId(), inviterUid = "uidA", inviterName = "Me",
        inviterKey = TestSigner().publicKeyB64, secret = CryptoUtils.b64(CryptoUtils.randomBytes(32)),
        firebase = cfg, turn = turn,
    )

    @Test fun roundTrip() {
        val p = payload()
        assertEquals(p, InviteCodec.decode(InviteCodec.encode(p)))
        val q = payload(turn = null)
        assertEquals(q, InviteCodec.decode(InviteCodec.encode(q)))
    }

    @Test fun rejectsGarbage() {
        assertNull(InviteCodec.decode("hello"))
        assertNull(InviteCodec.decode(InviteCodec.PREFIX + "!!!"))
        assertNull(InviteCodec.decode(InviteCodec.encode(payload().copy(secret = "c2hvcnQ"))))
        assertNull(InviteCodec.decode(InviteCodec.encode(payload().copy(inviterKey = "bm90LWEta2V5"))))
    }

    @Test fun parsesGoogleServicesJson() {
        val json = """
        {"project_info":{"project_number":"555","project_id":"onecall-x","storage_bucket":"b"},
         "client":[
          {"client_info":{"mobilesdk_app_id":"1:555:android:other","android_client_info":{"package_name":"com.other"}},
           "api_key":[{"current_key":"WRONG"}]},
          {"client_info":{"mobilesdk_app_id":"1:555:android:abc","android_client_info":{"package_name":"com.onecall.app"}},
           "api_key":[{"current_key":"AIzaRIGHT"}]}]}
        """.trimIndent()
        assertEquals(
            FirebaseConfig("AIzaRIGHT", "1:555:android:abc", "onecall-x", "555"),
            FirebaseConfig.fromGoogleServicesJson(json, "com.onecall.app"),
        )
    }
}
