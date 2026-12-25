package com.celsoazevedo.radiohz.playback.cast

import java.io.ByteArrayOutputStream
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * What a Cast device proves itself with, under a root certificate of the tests' own: Google's
 * chain, but with keys made here. The JDK makes no certificates outside its keytool, so they are
 * written here, in DER.
 */
internal object TestCastCertificates {
    val rootKeys = keys()
    val makerKeys = keys()
    val deviceKeys = keys()
    val strangerKeys = keys()

    val root = certificate("Root", rootKeys.public, "Root", rootKeys.private, isAuthority = true)
    val maker = certificate("Maker", makerKeys.public, "Root", rootKeys.private, isAuthority = true)

    /** A maker's certificate out of date for years, signed with SHA-1, as the first ones are. */
    val oldMaker =
        certificate(
            "Maker",
            makerKeys.public,
            "Root",
            rootKeys.private,
            isAuthority = true,
            until = -2_000,
            hash = "SHA1",
        )
    val strangerMaker =
        certificate("Maker", makerKeys.public, "Root", strangerKeys.private, isAuthority = true)
    val device = certificate("Device", deviceKeys.public, "Maker", makerKeys.private)

    /** The certificate of a connection, which the device makes for itself. */
    val connection = connection(from = -1, until = 1)

    fun connection(from: Long, until: Long) =
        certificate("tls", deviceKeys.public, "tls", deviceKeys.private, from, until)

    /**
     * A certificate valid between the days [from] and [until], counted from now, [keyUsage] being
     * the bits of its Key Usage.
     */
    fun certificate(
        subject: String,
        key: PublicKey,
        issuer: String,
        issuerKey: PrivateKey,
        from: Long = -4_000,
        until: Long = 1_000,
        isAuthority: Boolean = false,
        keyUsage: Int = if (isAuthority) CERTIFICATE_SIGNING else DIGITAL_SIGNATURE,
        hash: String = "SHA256",
    ): X509Certificate {
        val algorithm = sequence(der(OID, if (hash == "SHA1") SHA1_WITH_RSA else SHA256_WITH_RSA))
        val authority = if (isAuthority) sequence(der(BOOLEAN, byteArrayOf(-1))) else sequence()
        val body =
            sequence(
                der(VERSION, der(INTEGER, byteArrayOf(2))),
                der(INTEGER, byteArrayOf(1)),
                algorithm,
                name(issuer),
                sequence(day(from), day(until)),
                name(subject),
                key.encoded,
                der(
                    EXTENSIONS,
                    sequence(
                        extension(BASIC_CONSTRAINTS, authority),
                        extension(KEY_USAGE, der(BITS, byteArrayOf(0, keyUsage.toByte()))),
                    ),
                ),
            )
        val signed =
            sequence(body, algorithm, der(BITS, byteArrayOf(0) + sign(body, issuerKey, hash)))
        return CertificateFactory.getInstance("X.509").generateCertificate(signed.inputStream())
            as X509Certificate
    }

    /** What a genuine device answers to [challenge] over the connection of [connection]. */
    fun proof(
        challenge: ByteArray,
        connection: X509Certificate = this.connection,
        chain: List<X509Certificate> = listOf(device, maker),
        nonce: ByteArray? = nonceOf(challenge),
        hash: String = "SHA256",
        signature: ByteArray =
            sign((nonce ?: ByteArray(0)) + connection.encoded, deviceKeys.private, hash),
    ): ByteArray {
        val response = ByteArrayOutputStream()
        response.protoBytes(1, signature)
        response.protoBytes(2, chain.first().encoded)
        chain.drop(1).forEach { response.protoBytes(3, it.encoded) }
        nonce?.let { response.protoBytes(5, it) }
        response.protoNumber(6, if (hash == "SHA1") 0 else 1)
        return ByteArrayOutputStream().apply { protoBytes(2, response.toByteArray()) }.toByteArray()
    }

    /** The answer of a device that cannot sign. */
    fun error(): ByteArray {
        val error = ByteArrayOutputStream().apply { protoNumber(1, 2) }
        return ByteArrayOutputStream().apply { protoBytes(3, error.toByteArray()) }.toByteArray()
    }

    fun sign(data: ByteArray, key: PrivateKey, hash: String = "SHA256"): ByteArray =
        Signature.getInstance("${hash}withRSA").run {
            initSign(key)
            update(data)
            sign()
        }

    private fun nonceOf(challenge: ByteArray): ByteArray? {
        var nonce: ByteArray? = null
        readProto(challenge) { _, _, body ->
            readProto(body!!) { field, _, value -> if (field == 2) nonce = value }
        }
        return nonce
    }

    fun keys(bits: Int = 2048): KeyPair =
        KeyPairGenerator.getInstance("RSA").apply { initialize(bits) }.generateKeyPair()

    private fun der(tag: Int, vararg parts: ByteArray): ByteArray {
        val size = parts.sumOf { it.size }
        val out = ByteArrayOutputStream()
        out.write(tag)
        if (size < 0x80) {
            out.write(size)
        } else {
            out.write(0x82)
            out.write(size ushr 8)
            out.write(size)
        }
        parts.forEach(out::write)
        return out.toByteArray()
    }

    private fun sequence(vararg parts: ByteArray) = der(SEQUENCE, *parts)

    private fun name(name: String) =
        sequence(der(SET, sequence(der(OID, COMMON_NAME), der(TEXT, name.encodeToByteArray()))))

    private fun extension(id: ByteArray, value: ByteArray) =
        sequence(der(OID, id), der(OCTETS, value))

    private fun day(fromNow: Long) =
        der(
            UTC_TIME,
            DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'")
                .withZone(ZoneOffset.UTC)
                .format(Instant.now().plus(fromNow, ChronoUnit.DAYS))
                .encodeToByteArray(),
        )

    private const val BOOLEAN = 0x01
    private const val INTEGER = 0x02
    private const val BITS = 0x03
    private const val OCTETS = 0x04
    private const val OID = 0x06
    private const val TEXT = 0x0C
    private const val UTC_TIME = 0x17
    private const val SEQUENCE = 0x30
    private const val SET = 0x31
    private const val VERSION = 0xA0
    private const val EXTENSIONS = 0xA3

    private const val DIGITAL_SIGNATURE = 0x80
    const val CERTIFICATE_SIGNING = 0x04
}

// Object identifiers, in DER.
private val COMMON_NAME = byteArrayOf(0x55, 4, 3)
private val KEY_USAGE = byteArrayOf(0x55, 0x1D, 15)
private val BASIC_CONSTRAINTS = byteArrayOf(0x55, 0x1D, 19)
private val RSA = byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 13, 1, 1)
private val SHA1_WITH_RSA = RSA + 5
private val SHA256_WITH_RSA = RSA + 11
