package io.github.oshai.kotlinlogging.logback.internal

import ch.qos.logback.classic.AsyncAppender
import ch.qos.logback.classic.Level
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.AppenderBase
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.test.fail
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.MDC

class LogbackAsyncAppenderTest {
  private val loggerContext =
    LogbackLoggerFactory.getLoggerContext() ?: fail("Logback logger context not found")
  private val appended = mutableListOf<String>()
  private lateinit var asyncAppender: AsyncAppender

  @BeforeEach
  fun setup() {
    loggerContext.reset()
    System.setProperty("kotlin-logging-to-logback", "true")
    val recordingAppender =
      object : AppenderBase<ILoggingEvent>() {
        override fun append(event: ILoggingEvent) {
          appended.add("${event.threadName} ${event.mdcPropertyMap} ${event.formattedMessage}")
        }
      }
    recordingAppender.context = loggerContext
    recordingAppender.start()
    asyncAppender = AsyncAppender()
    asyncAppender.context = loggerContext
    asyncAppender.addAppender(recordingAppender)
    asyncAppender.start()
    loggerContext.getLogger("asyncLogger").apply {
      level = Level.INFO
      addAppender(asyncAppender)
    }
  }

  @AfterEach
  fun teardown() {
    MDC.clear()
    System.clearProperty("kotlin-logging-to-logback")
    loggerContext.reset()
  }

  @Test
  fun asyncAppenderKeepsThreadNameAndMdcOfCaller() {
    MDC.put("requestId", "1")
    KotlinLogging.logger("asyncLogger").info { "async message" }
    asyncAppender.stop()

    assertEquals(listOf("${Thread.currentThread().name} {requestId=1} async message"), appended)
  }
}
