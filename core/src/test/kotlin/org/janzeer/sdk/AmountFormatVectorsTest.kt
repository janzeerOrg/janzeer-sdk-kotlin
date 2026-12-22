package org.janzeer.sdk

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The shared conformance vectors: every SDK prints exactly these strings. */
class AmountFormatVectorsTest {
    private val v = Json.parseToJsonElement(javaClass.getResource("/vectors/amount-format-vectors.json")!!.readText()).jsonObject

    @Test fun `formatJnz prints exactly the expected strings`() {
        val cases = v["format"]!!.jsonArray
        assertTrue(cases.size > 30)
        for (c in cases.map { it.jsonObject }) {
            val got = Amounts.formatJnz(
                c["amount"]!!.jsonPrimitive.content,
                decimals = c["decimals"]?.jsonPrimitive?.int ?: 8,
                trim = c["trim"]?.jsonPrimitive?.boolean ?: true,
                ticker = c["ticker"]?.jsonPrimitive?.boolean ?: true,
                group = c["group"]?.jsonPrimitive?.boolean ?: false,
            )
            assertEquals(c["expected"]!!.jsonPrimitive.content, got, c.toString())
        }
    }

    @Test fun `what is not an amount is rejected`() {
        for (a in v["rejectedAmounts"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertThrows(Exception::class.java, { Amounts.formatJnz(a) }, "\"$a\"")
    }

    @Test fun `a negative number of decimals is rejected`() {
        for (d in v["rejectedDecimals"]!!.jsonArray.map { it.jsonPrimitive.int }) {
            assertThrows(IllegalArgumentException::class.java) { Amounts.formatJnz("1.5", decimals = d) }
            assertThrows(IllegalArgumentException::class.java) { Amounts.formatJnz("1.5", decimals = d, trim = false) }
        }
    }

    @Test fun parseJnz() {
        for (c in v["parse"]!!.jsonArray.map { it.jsonObject })
            assertEquals(c["expected"]!!.jsonPrimitive.content, Amounts.parseJnz(c["input"]!!.jsonPrimitive.content))
    }
}
