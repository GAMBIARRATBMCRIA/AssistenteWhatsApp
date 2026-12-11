package br.com.assistentezap.whatsapp

import br.com.assistentezap.core.OperationStatus
import br.com.assistentezap.dialog.DemoGateway
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SwitchingGatewayTest {
    @Test fun realModeNeverFakesASend() = runBlocking {
        var demo = true
        val g = SwitchingGateway(DemoGateway(), WhatsAppGateway.NOT_YET) { demo }
        assertEquals(OperationStatus.SUCCESS, g.reply(null, "Maria", "oi").status)
        demo = false
        assertEquals(OperationStatus.UNAVAILABLE, g.reply(null, "Maria", "oi").status)
    }
}
