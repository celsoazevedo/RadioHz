package com.celsoazevedo.radiohz.playback.cast

import com.celsoazevedo.radiohz.playback.cast.TestCastCertificates.CERTIFICATE_SIGNING
import com.celsoazevedo.radiohz.playback.cast.TestCastCertificates.certificate
import com.celsoazevedo.radiohz.playback.cast.TestCastCertificates.connection
import com.celsoazevedo.radiohz.playback.cast.TestCastCertificates.device
import com.celsoazevedo.radiohz.playback.cast.TestCastCertificates.deviceKeys
import com.celsoazevedo.radiohz.playback.cast.TestCastCertificates.maker
import com.celsoazevedo.radiohz.playback.cast.TestCastCertificates.makerKeys
import com.celsoazevedo.radiohz.playback.cast.TestCastCertificates.oldMaker
import com.celsoazevedo.radiohz.playback.cast.TestCastCertificates.proof
import com.celsoazevedo.radiohz.playback.cast.TestCastCertificates.root
import com.celsoazevedo.radiohz.playback.cast.TestCastCertificates.sign
import com.celsoazevedo.radiohz.playback.cast.TestCastCertificates.strangerKeys
import com.celsoazevedo.radiohz.playback.cast.TestCastCertificates.strangerMaker
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.cert.X509Certificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The proof of a genuine Cast device, right and wrong in each way it can be. */
class CastAuthenticationTest {
    private val authentication = authentication()

    private fun authentication(over: X509Certificate = connection) =
        CastAuthentication(over, listOf(root))

    private fun accepts(answer: ByteArray) =
        assertEquals(CastProof.Genuine, authentication.check(answer))

    /** That [answer] is refused for the reason that names [why], and not for another. */
    private fun refuses(
        why: String,
        answer: ByteArray?,
        by: CastAuthentication = authentication,
    ) {
        val refused = assertThrows(NotCastDevice::class.java) { by.check(answer) }
        assertTrue("$refused", why in refused.message.orEmpty())
    }

    @Test
    fun aGenuineDeviceIsAccepted() {
        accepts(proof(authentication.challenge()))
        // The order of the certificates between is the device's own business.
        accepts(proof(authentication.challenge(), chain = listOf(device, strangerMaker, maker)))
    }

    @Test
    fun aDeviceFromBeforeNoncesAndSha256IsAccepted() {
        accepts(proof(authentication.challenge(), nonce = null, hash = "SHA1"))
    }

    @Test
    fun certificatesMerelyOutOfDateAreAccepted() {
        accepts(proof(authentication.challenge(), chain = listOf(device, oldMaker)))
        val oldDevice =
            certificate("Device", deviceKeys.public, "Maker", makerKeys.private, until = -3_000)
        accepts(proof(authentication.challenge(), chain = listOf(oldDevice, oldMaker)))
        accepts(proof(authentication.challenge(), chain = listOf(oldDevice, maker)))
    }

    @Test
    fun aDeviceThatCannotTellIsNeitherGenuineNorRefused() {
        assertEquals(CastProof.None, authentication.check(TestCastCertificates.error()))
    }

    @Test
    fun aWrongSignatureIsRefused() {
        val challenge = authentication.challenge()
        refuses("wrong signature", proof(challenge, signature = ByteArray(256)))
        val stranger = sign(connection.encoded, strangerKeys.private)
        refuses("signature", proof(challenge, nonce = null, signature = stranger))
        refuses("signature", proof(challenge, signature = ByteArray(0)))
    }

    @Test
    fun theProofOfAnotherConnectionIsRefused() {
        val another = TestCastCertificates.connection(from = -1, until = 2)
        refuses("wrong signature", proof(authentication.challenge(), connection = another))
    }

    @Test
    fun theAnswerToAnotherChallengeIsToldApartOnceItsSignatureIsRight() {
        val another = authentication().challenge()
        assertEquals(CastProof.AnotherChallenge, authentication.check(proof(another)))
        refuses("wrong signature", proof(another, signature = ByteArray(256)))
    }

    @Test
    fun certificatesThatLeadToAnotherRootAreRefused() {
        val challenge = authentication.challenge()
        refuses("Google did not issue", proof(challenge, chain = listOf(device, strangerMaker)))
        refuses("Google did not issue", proof(challenge, chain = listOf(device)))
        val byItself = certificate("Device", deviceKeys.public, "Device", deviceKeys.private)
        refuses("Google did not issue", proof(challenge, chain = listOf(byItself)))
    }

    @Test
    fun aCertificateThatMayNotIssueOthersDoesNot() {
        val noAuthority =
            certificate(
                "Maker",
                makerKeys.public,
                "Root",
                TestCastCertificates.rootKeys.private,
                keyUsage = CERTIFICATE_SIGNING,
            )
        val answer = proof(authentication.challenge(), chain = listOf(device, noAuthority))
        refuses("Google did not issue", answer)
    }

    @Test
    fun aCertificateNotForSigningIsRefused() {
        val other =
            certificate(
                "Device",
                deviceKeys.public,
                "Maker",
                makerKeys.private,
                keyUsage = CERTIFICATE_SIGNING,
            )
        refuses("not for signing", proof(authentication.challenge(), chain = listOf(other, maker)))
    }

    @Test
    fun aShortKeyIsRefused() {
        val short = TestCastCertificates.keys(bits = 1024)
        val weak = certificate("Device", short.public, "Maker", makerKeys.private)
        refuses("too short", proof(authentication.challenge(), chain = listOf(weak, maker)))
    }

    @Test
    fun aConnectionCertificateOutOfItsDaysIsRefused() {
        for ((from, until, why) in
            listOf(
                Triple(-3L, -1L, "not valid today"),
                Triple(1L, 2L, "not valid today"),
                Triple(-1L, 5L, "too long"),
            )) {
            val certificate = TestCastCertificates.connection(from, until)
            val over = authentication(certificate)
            refuses(why, proof(over.challenge(), connection = certificate), by = over)
        }
    }

    @Test
    fun anAnswerThatIsNoneIsRefused() {
        refuses("no answer", null)
        refuses("neither", ByteArray(0))
        refuses("cannot be read", byteArrayOf(1, 2, 3))
        refuses(
            "no certificate",
            ByteArrayOutputStream().apply { protoBytes(2, ByteArray(0)) }.toByteArray(),
        )
        // A field that says it is longer than the message.
        refuses("cannot be read", byteArrayOf(18, -1, -1, -1, -1, 7))
        val response = ByteArrayOutputStream().apply { protoBytes(2, byteArrayOf(48, 1)) }
        val malformed = ByteArrayOutputStream().apply { protoBytes(2, response.toByteArray()) }
        refuses("wrong", malformed.toByteArray())
    }

    @Test
    fun moreCertificatesThanAnyDeviceHasAreRefused() {
        val many = listOf(device) + List(11) { maker }
        refuses("too many", proof(authentication.challenge(), chain = many))
    }

    @Test
    fun googlesRootsAreTheOnesPublished() {
        val prints = castRoots.map { root ->
            MessageDigest.getInstance("SHA-256").digest(root.encoded).joinToString("") {
                "%02x".format(it)
            }
        }
        assertEquals(
            listOf(
                "809af14700b3fe2611ad597eb1584d6354313b64ccdb3390f097fa3e5826d6ca",
                "caf6d1e37b532203e01a76bf07187bb731ccd38801565ab2211a2c0ab7f3bc46",
            ),
            prints,
        )
    }
}
