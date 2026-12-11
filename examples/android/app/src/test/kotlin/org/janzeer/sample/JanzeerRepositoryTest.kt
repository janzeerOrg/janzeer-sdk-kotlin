package org.janzeer.sample

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.janzeer.sample.data.AddressValidationResult
import org.janzeer.sample.data.JanzeerRepository
import org.janzeer.sdk.Amounts
import org.janzeer.sdk.client.NetworkException
import org.janzeer.sdk.crypto.Address
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class JanzeerRepositoryTest {

    private val sampleLower = "0x598b1301acef3baba6ce25e38dd17b723f7b98b1"
    private val sampleChecksum = Address.toChecksum(sampleLower)

    @Test
    fun validatesLowercaseAndEip55Addresses() {
        val lower = JanzeerRepository.validateAddress(sampleLower)
        assertTrue(lower is AddressValidationResult.Valid)
        lower as AddressValidationResult.Valid
        assertEquals(sampleLower, lower.canonical)
        assertEquals(sampleChecksum, lower.checksum)

        val mixed = JanzeerRepository.validateAddress(sampleChecksum)
        assertTrue(mixed is AddressValidationResult.Valid)
        assertEquals(sampleLower, (mixed as AddressValidationResult.Valid).canonical)
    }

    @Test
    fun rejectsMalformedAndBadChecksumAddresses() {
        assertTrue(JanzeerRepository.validateAddress("") is AddressValidationResult.Invalid)
        assertTrue(JanzeerRepository.validateAddress("0x1234") is AddressValidationResult.Invalid)

        // Flip casing of the first alphabetic hex character to break EIP-55 checksum.
        val chars = sampleChecksum.toCharArray()
        val idx = (2 until chars.size).first { chars[it].isLetter() }
        chars[idx] = if (chars[idx].isUpperCase()) chars[idx].lowercaseChar() else chars[idx].uppercaseChar()
        val brokenChecksum = String(chars)

        val res = JanzeerRepository.validateAddress(brokenChecksum)
        assertTrue(res is AddressValidationResult.Invalid)
        assertTrue((res as AddressValidationResult.Invalid).reason.contains("checksum", ignoreCase = true))
    }

    @Test
    fun extractsAddressFromQrUriPayloads() {
        assertEquals(
            sampleChecksum,
            JanzeerRepository.extractAddressFromScan("janzeer:$sampleChecksum?amount=10"),
        )
        assertEquals(
            sampleLower,
            JanzeerRepository.extractAddressFromScan("  $sampleLower  "),
        )
    }

    @Test
    fun fetchesBalanceAndTransfersViaSdkClient() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"timestamp":1796986786617,"version":"1.1.0","payload":600.00000000}"""),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "timestamp": 1796986787348,
                      "version": "1.1.0",
                      "payload": {
                        "total": 1,
                        "page": 0,
                        "pageSize": 20,
                        "totalPages": 1,
                        "list": [
                          {
                            "hash": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                            "timestamp": 1795705912372,
                            "fee": 0.01000000,
                            "senderAddress": "0x3919b41ad2446f7c4fffbcb5221f41035e67fd20",
                            "senderSignature": "sig",
                            "senderPublicKey": "0254a07c",
                            "blockHash": "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                            "status": true,
                            "amount": 100.00000000,
                            "recipientAddress": "$sampleLower",
                            "data": "bounty payout"
                          }
                        ]
                      }
                    }
                    """.trimIndent(),
                ),
        )
        server.start()

        JanzeerRepository().use { repo ->
            val overview = repo.fetchAccountOverview(server.url("/").toString(), sampleChecksum)
            assertEquals(sampleLower, overview.canonicalAddress)
            assertEquals(0, BigDecimal("600.00000000").compareTo(overview.balance))
            assertEquals("600 JNZ", Amounts.formatJnz(overview.balance))
            assertEquals(1, overview.transfersPage.list.size)
            assertEquals("bounty payout", overview.transfersPage.list.first().data)
        }
        server.shutdown()
    }

    @Test
    fun formatsFriendlyErrorWhenNodeUnreachable() {
        val msg = JanzeerRepository.formatFriendlyError(
            NetworkException("Connection refused"),
            "https://unreachable.example",
        )
        assertTrue(msg.contains("Cannot reach node"))
        assertTrue(msg.contains("https://unreachable.example"))
    }
}
