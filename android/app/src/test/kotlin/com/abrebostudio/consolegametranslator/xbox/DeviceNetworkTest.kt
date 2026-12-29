// SPDX-License-Identifier: AGPL-3.0-only
package com.abrebostudio.consolegametranslator.xbox

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Xbox stream dropping because of the phone's own network. CouchSubs' DeviceNetworkTest and its shared cases
 * (fixtures/device-network.json) without the PS5's part (docs/couchsubs-alinanlar.md).
 */
class DeviceNetworkTest {
    private val fixture = JSONObject(javaClass.classLoader!!.getResourceAsStream("fixtures/device-network.json")!!
        .bufferedReader().use { it.readText() })

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

    /** Her durumun adımları: ad, adım. */
    private fun steps(group: String, start: () -> (String, JSONObject) -> Unit) {
        val cases = fixture.getJSONArray(group).objects()
        assertTrue(cases.isNotEmpty())
        for (item in cases) {
            val run = start()
            item.getJSONArray("steps").objects().forEachIndexed { index, step -> run("${item.getString("name")} #$index", step) }
        }
    }

    @Test fun stateCases() = steps("state") {
        val state = DeviceNetworkState();
        { label, step ->
            val now = step.getLong("at")
            when {
                step.has("online") -> state.update(step.getBoolean("online"), now)
                step.has("cause") -> {
                    val cause = step.getJSONObject("cause")
                    val found = state.cause(if (cause.isNull("lastFrame")) null else cause.getLong("lastFrame"), cause.getLong("attempt"))
                    val expected = step.optJSONObject("expect")
                    assertEquals(label, expected?.getLong("seconds"), found?.seconds(now))
                    assertEquals(label, expected?.getBoolean("offline"), found?.let { it.returnedMs == null })
                }
                else -> assertEquals(label, when (val expected = step.get("expect")) {
                    "ready" -> DeviceNetworkState.RetryStep.Ready
                    "giveUp" -> DeviceNetworkState.RetryStep.GiveUp
                    else -> DeviceNetworkState.RetryStep.Wait((expected as Number).toLong())
                }, state.retryStep(step.getLong("retrySince"), now))
            }
        }
    }

    private fun kind(name: String) = XboxError.valueOf(name.replace(Regex("([A-Z])"), "_$1").uppercase(java.util.Locale.ROOT))

    @Test fun xboxCases() = steps("xbox") {
        var now = 0L
        val machine = XboxSessionMachine(clock = { now });
        { label, step ->
            // Saat 0 "görüntü yok" sayılır; anlar bir saniye kaydırılır.
            now = step.getLong("at") + 1000
            if (step.has("picture")) {
                machine.start()
                machine.played()
                machine.status("Provisioned", null)
                assertTrue(label, machine.streaming())
            } else {
                val action = machine.fail(kind(step.getString("fail")), step.getString("message"),
                    permanent = step.optBoolean("permanent"), deviceNetwork = step.getBoolean("device"))
                val expected = step.getJSONObject("expect")
                assertEquals(label, XboxSessionMachine.Action.Retry(if (expected.isNull("delay")) null else expected.getLong("delay")), action)
                assertEquals(label, expected.getInt("deviceAttempt"), machine.deviceNetworkAttempt)
                assertEquals(label, expected.getBoolean("dropLimit"), machine.dropLimitReached)
                assertEquals(label, expected.getBoolean("deviceLimit"), machine.deviceNetworkLimitReached)
            }
        }
    }

    @Test fun logLines() {
        val lines = fixture.getJSONObject("lines")
        for (line in lines.getJSONArray("drop").objects())
            assertEquals(line.getString("expect"), DeviceNetworkState.dropLine(line.getLong("seconds"), line.getBoolean("offline"), line.getInt("attempt")))
        val returned = lines.getJSONObject("returned")
        assertEquals(returned.getString("expect"), DeviceNetworkState.returnedLine(returned.getLong("seconds")))
        assertEquals(lines.getString("limit"), DeviceNetworkState.LIMIT_LINE)
        assertEquals(lines.getString("waitLimit"), DeviceNetworkState.WAIT_LIMIT_LINE)
    }

    /** Xbox'ın yanıtları (ret, başka yayında, giriş, hata kodu, görüntüsüz bağlantı) telefonun ağına yazılmaz. */
    @Test fun answersFromTheXboxAreNeverThePhonesNetwork() {
        for (kind in listOf(XboxError.SIGN_IN_REQUIRED, XboxError.NO_XBOX_ACCOUNT, XboxError.BUSY, XboxError.CONSOLE_UNAVAILABLE,
            XboxError.NO_FIRST_FRAME, XboxError.CODE_EXPIRED)) assertFalse(kind.name, XboxSessionMachine.canBeDeviceNetwork(kind, "x"))
        assertFalse(XboxSessionMachine.canBeDeviceNetwork(XboxError.SERVICE, "Xbox service HTTP 500: {\"code\":\"X1\"}"))
        assertFalse(XboxSessionMachine.canBeDeviceNetwork(XboxError.TIMEOUT, "Timed out waiting for Cloud Streaming Service to be ready"))
        assertTrue(XboxSessionMachine.canBeDeviceNetwork(XboxError.NETWORK, "Unable to resolve host: Offline"))
    }

    /** A phone whose home address was never seen (mobile data, its own hotspot) is never called offline. */
    @Test fun theAddressesAreReadAgainAtEveryQuestion() {
        var now = 1000L
        var addresses = emptyList<String>()
        val network = DeviceNetwork({ now }) { addresses }
        assertNull(network.cause(null, 0))
        assertEquals(DeviceNetworkState.RetryStep.Ready, network.retryStep(1000))
        addresses = listOf("192.168.1.40")
        assertNull(network.cause(null, 0))
        addresses = emptyList()
        now = 5000
        assertEquals(DeviceNetworkState.RetryStep.Wait(DeviceNetworkState.POLL_MS), network.retryStep(5000))
        assertTrue(network.isOffline)
        addresses = listOf("192.168.1.41")
        now = 17_000
        assertEquals(DeviceNetwork.Cause(12, false), network.cause(4000, 1000))
        assertEquals(12, network.lastOutageSeconds)
        assertEquals(DeviceNetworkState.RetryStep.Wait(DeviceNetworkState.RETURN_SETTLE_MS), network.retryStep(17_000))
        now = 19_000
        assertEquals(DeviceNetworkState.RetryStep.Ready, network.retryStep(17_000))
    }

    /** A wrong reading of the addresses must not stop a running stream. */
    @Test fun anErrorWhileReadingIsAnOutageOnlyOnceTheNetworkWasSeen() {
        val network = DeviceNetwork({ 1000L }) { throw java.net.SocketException("x") }
        assertNull(network.cause(null, 0))
        assertFalse(network.isOffline)
    }

    /** The app's texts are chosen by these names (test/xbox_beta_test.dart). */
    @Test fun theAppHearsOfThePhonesNetwork() = with(XboxRemotePlay) {
        assertEquals("DEVICE_NETWORK", XboxSessionState.Problem(XboxError.DEVICE_NETWORK, null, null).name())
        assertEquals("STOPPED_DEVICE_NETWORK",
            XboxSessionState.Problem(XboxError.DEVICE_NETWORK, XboxSessionMachine.StopKind.DEVICE_NETWORK, null).name())
    }
}
