package com.milan.b01.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VehicleParserTest {

    @Test
    fun `parses cloud abilities rights and func config from vehicle node`() {
        val root = JSONObject(
            """
            {
              "data": {
                "vehicles": [
                  {
                    "vin": "VIN1234567890",
                    "carType": "B01",
                    "vehicleName": "我的 B01",
                    "abilities": ["seat_heat", "sunshade"],
                    "rights": ["lock", "unlock"],
                    "module_rights": {"share": true},
                    "funcConfig": {"fridge": false, "seat_heat": true}
                  }
                ]
              }
            }
            """.trimIndent(),
        )

        val vehicle = VehicleParser.parse(root).single()

        assertEquals(setOf("seat_heat", "sunshade"), vehicle.capabilities.abilities)
        assertEquals(setOf("lock", "unlock"), vehicle.capabilities.rights)
        assertEquals(setOf("share"), vehicle.capabilities.moduleRights)
        assertEquals(setOf("seat_heat"), vehicle.capabilities.funcConfig)
        assertTrue(vehicle.capabilities.known)
    }

    @Test
    fun `accepts object shaped abilities and comma separated rights`() {
        val root = JSONObject(
            """
            {
              "vin": "VIN1234567890",
              "carType": "B01",
              "abilities": [{"name": "seat_heat"}, {"code": "sunroof"}],
              "rights": "lock, unlock; climate"
            }
            """.trimIndent(),
        )

        val vehicle = VehicleParser.parse(root).single()

        assertEquals(setOf("seat_heat", "sunroof"), vehicle.capabilities.abilities)
        assertEquals(setOf("lock", "unlock", "climate"), vehicle.capabilities.rights)
    }

    @Test
    fun `numeric ability codes stay unknown instead of blocking named abilities`() {
        val root = JSONObject(
            """
            {
              "vin": "VIN1234567890",
              "carType": "B01",
              "abilities": [101, 102],
              "rights": [{"id": 7, "name": "lock"}]
            }
            """.trimIndent(),
        )

        val vehicle = VehicleParser.parse(root).single()

        assertFalse(vehicle.capabilities.abilitiesKnown)
        assertEquals(setOf("lock"), vehicle.capabilities.rights)
    }

    @Test
    fun `missing ability payload stays unknown instead of all false`() {
        val root = JSONObject(
            """{"vin":"VIN1234567890","carType":"B01","vehicleName":"我的 B01"}""",
        )

        val vehicle = VehicleParser.parse(root).single()

        assertFalse(vehicle.capabilities.known)
        assertTrue(vehicle.capabilities.abilities.isEmpty())
        assertTrue(vehicle.capabilities.rights.isEmpty())
    }
}
