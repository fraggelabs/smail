package dev.fraggelabs.smail.core.mail

import jakarta.mail.Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.minidns.dnsmessage.DnsMessage
import org.minidns.dnsmessage.Question
import org.minidns.record.Record
import java.util.Properties

class MailDependenciesSmokeTest {
    @Test
    fun `angus mail session and minidns wire builder initialize cleanly`() {
        val session = Session.getInstance(Properties())
        assertNotNull(session.getStore("imaps"))
        assertNotNull(session.getTransport("smtps"))

        val query = DnsMessage.builder()
            .setRecursionDesired(true)
            .setQuestion(Question("_imaps._tcp.example.org", Record.TYPE.SRV))
            .build()
        val wireBytes = query.toArray()
        val parsed = DnsMessage(wireBytes)
        assertEquals("_imaps._tcp.example.org", parsed.question.name.toString())
    }
}
