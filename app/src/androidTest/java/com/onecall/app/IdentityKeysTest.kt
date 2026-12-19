package com.onecall.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.onecall.app.security.CryptoUtils
import com.onecall.app.security.IdentityKeys
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IdentityKeysTest {
    @Test fun keystoreSignaturesVerifyWithPublishedKey() {
        IdentityKeys.ensure()
        val data = "hello".toByteArray()
        val sig = IdentityKeys.sign(data)
        assertTrue(CryptoUtils.verifySignature(IdentityKeys.publicKeyB64, data, sig))
        assertFalse(CryptoUtils.verifySignature(IdentityKeys.publicKeyB64, "hellO".toByteArray(), sig))
    }

    @Test fun privateKeyIsNotExportable() {
        IdentityKeys.ensure()
        assertNull(IdentityKeys.privateKeyEncodedForTest())
    }
}
