package com.celsoazevedo.radiohz.playback.cast

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertPathBuilder
import java.security.cert.CertPathBuilderException
import java.security.cert.CertStore
import java.security.cert.CertificateFactory
import java.security.cert.CollectionCertStoreParameters
import java.security.cert.PKIXBuilderParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509CertSelector
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.Date
import java.util.concurrent.TimeUnit

internal const val NS_AUTHENTICATION = "urn:x-cast:com.google.cast.tp.deviceauth"

/** What a Cast device answers when it is asked to prove itself, where that is not wrong. */
internal enum class CastProof {
    Genuine,

    /** Google's certificate and the signature are right, but not over the challenge sent to it. */
    AnotherChallenge,

    /** The device says that it cannot tell. */
    None,
}

/** The other end claims to be a Cast device, and what it shows for it is wrong. */
internal class NotCastDevice(why: String, cause: Throwable? = null) : Exception(why, cause)

/**
 * The Cast protocol's own proof that the other end is a genuine Cast device, asked once for each
 * connection. The device signs the certificate of the TLS connection, after the [nonce] sent to it,
 * with a key whose certificate Google issued to its maker; nobody else can, not even by passing on
 * what a genuine device answers, whose TLS certificate is another.
 *
 * The messages are those of `cast_channel.proto`
 * (https://chromium.googlesource.com/openscreen/+/refs/heads/main/cast/common/channel/proto/), and
 * the checks those of Chromium's `cast_auth_util.cc` and `cast_cert_validator.cc`
 * (https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/media_router/common/providers/cast/),
 * with one difference: certificates that are merely out of date are never refused, for old Cast
 * devices have no newer ones. A nonce that is not the one sent is let through, as Chromium does,
 * and told apart ([CastProof.AnotherChallenge]). Revocation is not checked: the app has no list of
 * its own to compare with.
 */
internal class CastAuthentication(
    private val certificate: X509Certificate,
    private val roots: List<X509Certificate> = castRoots,
    private val now: Date = Date(),
) {
    private val nonce = ByteArray(NONCE_BYTES).also { SecureRandom().nextBytes(it) }

    /** What the device is asked: to sign with SHA-256, RSA with PKCS #1 v1.5 being the default. */
    fun challenge(): ByteArray {
        val challenge = ByteArrayOutputStream()
        challenge.protoBytes(2, nonce)
        challenge.protoNumber(3, SHA_256)
        return ByteArrayOutputStream()
            .apply { protoBytes(1, challenge.toByteArray()) }
            .toByteArray()
    }

    /** What [answer] proves. Throws [NotCastDevice] for a proof that is wrong. */
    fun check(answer: ByteArray?): CastProof =
        try {
            checkAnswer(answer ?: throw NotCastDevice("no answer in the message"))
        } catch (e: IOException) {
            throw NotCastDevice("an answer that cannot be read", e)
        } catch (e: GeneralSecurityException) {
            throw NotCastDevice("certificates or a signature that are wrong", e)
        } catch (e: RuntimeException) {
            // As Android's readers of certificates and keys do for some that are malformed.
            throw NotCastDevice("certificates or a signature that are malformed", e)
        }

    private fun checkAnswer(answer: ByteArray): CastProof {
        var response: ByteArray? = null
        var error = false
        readProto(answer) { field, _, value ->
            if (field == 2) response = value
            if (field == 3) error = true
        }
        if (error) return CastProof.None
        val proof = Proof(response ?: throw NotCastDevice("neither a proof nor an error"))
        checkOwnCertificate()
        // A device that does not know of nonces sends none back, and signs without it.
        val echoed = proof.nonce
        val device = checkedDevice(proof.certificates)
        val signed =
            Signature.getInstance(if (proof.hash == SHA_256) "SHA256withRSA" else "SHA1withRSA")
        signed.initVerify(device.publicKey)
        echoed?.let(signed::update)
        signed.update(certificate.encoded)
        if (!signed.verify(proof.signature)) throw NotCastDevice("a wrong signature")
        return if (echoed == null || echoed.contentEquals(nonce)) CastProof.Genuine
        else CastProof.AnotherChallenge
    }

    /**
     * The connection's own certificate is made by the device every day or two. Its dates are those
     * of the signature: one that is out of date, or valid for long, may have been taken from
     * elsewhere.
     */
    private fun checkOwnCertificate() {
        val latest = Date(now.time + TimeUnit.DAYS.toMillis(LONGEST_DAYS))
        if (certificate.notBefore > now || certificate.notAfter < now) {
            throw NotCastDevice("a connection certificate that is not valid today")
        }
        if (certificate.notAfter > latest) {
            throw NotCastDevice("a connection certificate valid for too long")
        }
    }

    /** The certificate of the device, the first of [encoded], once it leads to one of the roots. */
    private fun checkedDevice(encoded: List<ByteArray>): X509Certificate {
        val factory = CertificateFactory.getInstance("X.509")
        val certificates = encoded.map {
            factory.generateCertificate(it.inputStream()) as X509Certificate
        }
        val device = certificates.first()
        if (device.publicKey !is RSAPublicKey) throw NotCastDevice("a key that is not RSA")
        val keys = certificates.map { it.publicKey }.filterIsInstance<RSAPublicKey>()
        if (keys.any { it.modulus.bitLength() < SHORTEST_KEY_BITS }) {
            throw NotCastDevice("a key that is too short")
        }
        if (device.keyUsage?.get(DIGITAL_SIGNATURE) != true) {
            throw NotCastDevice("a certificate that is not for signing")
        }
        if (
            device.extendedKeyUsage?.none { it == CLIENT_AUTHENTICATION || it == ANY_USE } == true
        ) {
            throw NotCastDevice("a certificate that is not for devices")
        }
        // A certificate out of date is taken as on its last day.
        val days = certificates.map { it.notAfter }.filter { it < now }.sortedDescending()
        var refused: CertPathBuilderException? = null
        for (day in listOf(now) + days) {
            try {
                CertPathBuilder.getInstance("PKIX").build(pathOf(device, certificates, day))
                return device
            } catch (e: CertPathBuilderException) {
                refused = refused ?: e
            }
        }
        throw NotCastDevice("a certificate that Google did not issue", refused)
    }

    private fun pathOf(device: X509Certificate, certificates: List<X509Certificate>, day: Date) =
        PKIXBuilderParameters(
                roots.map { TrustAnchor(it, null) }.toSet(),
                X509CertSelector().apply { certificate = device },
            )
            .apply {
                date = day
                isRevocationEnabled = false
                addCertStore(
                    CertStore.getInstance(
                        "Collection",
                        CollectionCertStoreParameters(certificates),
                    ),
                )
            }

    /** An `AuthResponse`, read. */
    private class Proof(bytes: ByteArray) {
        /** The device's certificate, and those between it and Google's. */
        val certificates: List<ByteArray>
        var signature = ByteArray(0)
            private set

        var nonce: ByteArray? = null
            private set

        var hash = SHA_1
            private set

        init {
            var device: ByteArray? = null
            val between = mutableListOf<ByteArray>()
            readProto(bytes) { field, number, value ->
                when (field) {
                    1 -> signature = value ?: signature
                    2 -> device = value
                    3 -> {
                        if (between.size == MOST_CERTIFICATES) {
                            throw NotCastDevice("too many certificates")
                        }
                        value?.let(between::add)
                    }
                    5 -> nonce = value?.takeIf { it.isNotEmpty() }
                    6 -> hash = number.toInt()
                }
            }
            certificates = listOf(device ?: throw NotCastDevice("no certificate")) + between
        }
    }

    private companion object {
        const val NONCE_BYTES = 16
        const val SHA_1 = 0
        const val SHA_256 = 1
        const val LONGEST_DAYS = 4L
        const val MOST_CERTIFICATES = 10
        const val SHORTEST_KEY_BITS = 2048

        /** Its place in [X509Certificate.getKeyUsage]. */
        const val DIGITAL_SIGNATURE = 0
        const val CLIENT_AUTHENTICATION = "1.3.6.1.5.5.7.3.2"
        const val ANY_USE = "2.5.29.37.0"
    }
}

/**
 * Google's two root certificates for Cast devices, as Chromium has them
 * (`certificate/cast_root_ca_cert_der-inc.h` and `eureka_root_ca_der-inc.h`, in the folder of
 * [CastAuthentication]'s checks).
 */
internal val castRoots: List<X509Certificate> by lazy {
    val factory = CertificateFactory.getInstance("X.509")
    listOf(CAST_ROOT, EUREKA_ROOT).map {
        factory.generateCertificate(Base64.getMimeDecoder().decode(it).inputStream())
            as X509Certificate
    }
}

/**
 * Cast Root CA, valid to 28 March 2034. SHA-256:
 * 809af14700b3fe2611ad597eb1584d6354313b64ccdb3390f097fa3e5826d6ca
 */
private const val CAST_ROOT =
    """
MIIDxTCCAq2gAwIBAgIBAjANBgkqhkiG9w0BAQUFADB1MQswCQYDVQQGEwJVUzETMBEGA1UECAwKQ2FsaWZvcm5p
YTEWMBQGA1UEBwwNTW91bnRhaW4gVmlldzETMBEGA1UECgwKR29vZ2xlIEluYzENMAsGA1UECwwEQ2FzdDEVMBMG
A1UEAwwMQ2FzdCBSb290IENBMB4XDTE0MDQwMjE3MzQyNloXDTM0MDMyODE3MzQyNlowdTELMAkGA1UEBhMCVVMx
EzARBgNVBAgMCkNhbGlmb3JuaWExFjAUBgNVBAcMDU1vdW50YWluIFZpZXcxEzARBgNVBAoMCkdvb2dsZSBJbmMx
DTALBgNVBAsMBENhc3QxFTATBgNVBAMMDENhc3QgUm9vdCBDQTCCASIwDQYJKoZIhvcNAQEBBQADggEPADCCAQoC
ggEBALrZZZ3aOdPBd/bU0K6PWAhoOUqV7XDP/XkIqarl6binLaBnR4qeyc9wswWHaRHscJiXw+bDw+u9xrA9/E/B
Xjif2s9zMAZbeTfBXoyHR5SaQZIq1pXEcVwnXQixgMaSvRvjQZeh7HWfVZ4+n48cx2VkB9OzlqEEn5HE3gp7bNnI
wHgxoBlCqeiD48788c7CLiRGlQkZysBGsuUButdP87/2aa2ZBPqgBzkO5t9RRwfA5KlcS5TFL7OgMH/nlWuyrzIN
8YzVbct7R6cIq8sno03PSlrxBdH4YsUQKnRpquZLlvub2GPkWGbTrYpu/3te+aVWHi2CMVvw4iTmQUofrhMCAwEA
AaNgMF4wDwYDVR0TBAgwBgEB/wIBAjAdBgNVHQ4EFgQUfJoefd95VLzXzF7KmYZFeWV0KBkwHwYDVR0jBBgwFoAU
fJoefd95VLzXzF7KmYZFeWV0KBkwCwYDVR0PBAQDAgEGMA0GCSqGSIb3DQEBBQUAA4IBAQCA9Fr7PSgZUSDX1PsS
l0pl8lg1kncwavHXtlEaf5rNx3sDQq1VagCv8OEGwr1reHXb/kERU0o5u5o6xlk0Lywz47LWXH/deOtxWznag5DF
MeI/I+/a6ystd17ew0PSyWtZgsrV7fqhZFvL8Q0aYuGc6KcYcPBfF5b47Ybbrh3gzz5dLu4WbZUrPP2X8wVaJGhN
Obb45Fi69eAmeFHFW11OCeVsR4t6Wi6JU+bMNlsmPPhyQwKC0ivN8NOj7BM+UtWDPQfcHUNlejMCAaPOt9ZgUTsJ
wiOKMv6YGWBik4XNNEbb1SMPedp3ACoCbYNYzgN3NeGjIJPCSqKkRhx1LB9N
"""

/**
 * Eureka Root CA, of the first Chromecasts, valid to 12 December 2032. SHA-256:
 * caf6d1e37b532203e01a76bf07187bb731ccd38801565ab2211a2c0ab7f3bc46
 */
private const val EUREKA_ROOT =
    """
MIIDwzCCAqugAwIBAgIBATANBgkqhkiG9w0BAQUFADB8MQswCQYDVQQGEwJVUzETMBEGA1UECAwKQ2FsaWZvcm5p
YTEWMBQGA1UEBwwNTW91bnRhaW4gVmlldzETMBEGA1UECgwKR29vZ2xlIEluYzESMBAGA1UECwwJR29vZ2xlIFRW
MRcwFQYDVQQDDA5FdXJla2EgUm9vdCBDQTAeFw0xMjEyMTcyMjM5MzNaFw0zMjEyMTIyMjM5MzNaMHwxCzAJBgNV
BAYTAlVTMRMwEQYDVQQIDApDYWxpZm9ybmlhMRYwFAYDVQQHDA1Nb3VudGFpbiBWaWV3MRMwEQYDVQQKDApHb29n
bGUgSW5jMRIwEAYDVQQLDAlHb29nbGUgVFYxFzAVBgNVBAMMDkV1cmVrYSBSb290IENBMIIBIjANBgkqhkiG9w0B
AQEFAAOCAQ8AMIIBCgKCAQEAuRHQ6hLcMuHfXDNrGXMdnZ7QOXa/pYQJpv1ubencjzZO6YgCvZ/06ET9TPWaAlZq
RypjbFhFzHxmJNx5ecMqpLKLoPeitc0Gftu+7AyG8g0kYHSEyikjhALYp+078ewmR1TjsS3mZA/2csXpmFIXwPzy
LCDIQPhHyTKeO5exi/WYJHBjZhnBUugEBT1fjbzYS693mG8feNG2UCdN5OwUaWcfWK+poBEmPJQyB3/X6Wkfrj9P
Y4qPidbyGXhcIY6xtlfYwOHufW7d8ToKavG6//mDL9y1pCAXYzbvyGIZzFbOsuoxiUt4WMG/AxOZ4BLyiKqblNrd
dnkXHjTRCsQHRQIDAQABo1AwTjAdBgNVHQ4EFgQURE4qR1jYuUiR9k/OdKkdMpqNjekwHwYDVR0jBBgwFoAURE4q
R1jYuUiR9k/OdKkdMpqNjekwDAYDVR0TBAUwAwEB/zANBgkqhkiG9w0BAQUFAAOCAQEAP8gmoG5cBUB5oZipM95o
dIXurrccM1mwEd6f9E/T61EJfUd+blGF9FTNg5glsbqwV+yT2xLi7FFJepZzm8iWbYWM0+E8+jLiWAx3bYcMNAGq
MKl24MDn214b6RAwpOAJSSa5WM1aB+VQdd6aO/ZTfrFTXkUnTxfjCDOyUAq79PwllyneQXUw+nc4qmWKc0/qEXvr
fBdgJw68PnZS2IvtGvjrN7sR/a5wFwr+4K0Gsx9pinIEwsAzC9YvY0wzERS4YjaIxQNlARmj7wC7bw6S/zQcodYx
0Fxen5l9x8q9fHIL9Fylfm4EqNKZLFEBFP6iSPB+voQNtNPi8w593ov1Mw==
"""
