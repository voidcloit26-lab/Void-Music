package void.guardian.attestation

import com.android.keyattestation.verifier.*
import com.android.keyattestation.verifier.challengecheckers.ChallengeMatcher
import com.google.gson.JsonParser
import com.google.protobuf.ByteString
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.net.URI
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.Instant
import java.util.Base64
import javax.net.ssl.HttpsURLConnection

private const val PACKAGE = "online.voidbot.music"
private const val SIGNER = "775089dff319005af0bd78aa0e6ffe9bad1b264d55e8eec4f961d2bf94d43f84"
private val signerBytes = ByteString.copyFrom(SIGNER.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
private val minimumVersion = BigInteger.valueOf(75L)

// Fail closed on unavailable or malformed status; never use stale cached
// information or accept a client-selected endpoint.
private fun revokedSerials(): Set<String> {
    val connection = URI.create("https://android.googleapis.com/attestation/status")
        .toURL().openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        check(connection.responseCode == 200)
        val bytes = connection.inputStream.use { it.readNBytes(8 * 1024 * 1024 + 1) }
        require(bytes.size <= 8 * 1024 * 1024)
        val entries = JsonParser.parseString(bytes.toString(Charsets.UTF_8))
            .asJsonObject.getAsJsonObject("entries")
        return entries.entrySet().map { (serial, entry) ->
            require(serial.matches(Regex("[0-9a-fA-F]{1,64}")))
            val status = entry.asJsonObject.get("status").asString
            require(status == "REVOKED" || status == "SUSPENDED")
            BigInteger(serial, 16).toString(16)
        }.toSet()
    } finally {
        connection.disconnect()
    }
}

private fun verify(challenge: ByteArray, chain: List<X509Certificate>): String {
    require(challenge.size == 32 && chain.size in 1..10)
    val appId = AttestationApplicationId(
        setOf(AttestationPackageInfo(PACKAGE, minimumVersion)),
        setOf(signerBytes)
    )
    val revoked = revokedSerials()
    require(chain.none { it.serialNumber.toString(16) in revoked })
    val verifier = Verifier(
        GoogleTrustAnchors,
        { revoked },
        { Instant.now() },
        appId,
        ConstraintConfig(
            attestationApplicationId = AttestationApplicationIdConstraint.STRICT,
            additionalConstraints = com.google.common.collect.ImmutableList.of(
                SecurityLevelConstraint.MATCHES_CERTIFICATE
            )
        )
    )
    val result = verifier.verify(chain, ChallengeMatcher(challenge))
    check(result is VerificationResult.Success)
    // Only accept the attested leaf, never another certificate in the chain.
    check(result.publicKey.encoded.contentEquals(chain.first().publicKey.encoded))
    check(result.challenge.toByteArray().contentEquals(challenge))
    check(result.deviceLocked && result.verifiedBootState == VerifiedBootState.VERIFIED)
    check(result.securityLevel == SecurityLevel.TRUSTED_ENVIRONMENT ||
          result.securityLevel == SecurityLevel.STRONG_BOX)
    val description = requireNotNull(KeyDescription.parseFrom(chain.first()))
    val actual = requireNotNull(description.softwareEnforced.attestationApplicationId)
    // Upstream matching is existential. VOID requires exact singleton sets.
    check(actual.packages.size == 1 && actual.packages.single().name == PACKAGE &&
          actual.packages.single().version >= minimumVersion)
    check(actual.signatures == setOf(signerBytes))
    check(description.hardwareEnforced.origin == Origin.GENERATED)
    check(description.attestationSecurityLevel == description.keyMintSecurityLevel)
    val level = if (result.securityLevel == SecurityLevel.STRONG_BOX) "STRONGBOX" else "TEE"
    val key = Base64.getEncoder().encodeToString(result.publicKey.encoded)
    return "VOID-ATTEST-VERIFIED-v1\n$level\n$key"
}

// Trusted local subprocess only. Input: challenge, then one base64 DER cert
// per line, leaf first. No raw certificate, subject or exception logging.
fun main() {
    try {
        val raw = System.`in`.readNBytes(230_001)
        require(raw.size in 1..230_000)
        val lines = raw.toString(Charsets.US_ASCII).trimEnd('\n').split('\n')
        require(lines.size in 2..11)
        fun decode(value: String, maximum: Int): ByteArray {
            require(value.length in 1..22_000)
            val decoded = Base64.getDecoder().decode(value)
            require(decoded.size in 1..maximum)
            require(Base64.getEncoder().encodeToString(decoded) == value)
            return decoded
        }
        val challenge = decode(lines.first(), 32)
        val factory = CertificateFactory.getInstance("X.509")
        val chain = lines.drop(1).map { line ->
            val der = decode(line, 16384)
            val cert = factory.generateCertificate(ByteArrayInputStream(der)) as X509Certificate
            require(cert.encoded.contentEquals(der))
            cert
        }
        println(verify(challenge, chain))
    } catch (_: Exception) {
        System.err.println("VOID attestation denied")
        kotlin.system.exitProcess(1)
    }
}
