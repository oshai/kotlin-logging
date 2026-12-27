package io.github.oshai.kotlinlogging.logback.internal

import ch.qos.logback.classic.AsyncAppender
import ch.qos.logback.classic.Level
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.AppenderBase
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.fail
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.MDC

class LogbackAsyncAppenderTest {
  private val loggerContext =
    LogbackLoggerFactory.getLoggerContext() ?: fail("Logback logger context not found")
  private val logger = LogbackLoggerFactory.logger("asyncLogger")
  private val callerThreadName = Thread.currentThread().name
  private val appended = CopyOnWriteArrayList<AppendedEvent>()
  private val workerMayRead = CountDownLatch(1)
  private val workerDone = CountDownLatch(1)

  @BeforeEach
  fun setup() {
    loggerContext.reset()
    val recordingAppender =
      object : AppenderBase<ILoggingEvent>() {
        override fun append(event: ILoggingEvent) {
          MDC.put("worker", "true")
          workerMayRead.await(10, TimeUnit.SECONDS)
          appended.add(
            AppendedEvent(
              workerThreadName = Thread.currentThread().name,
              threadName = event.threadName,
              mdc = event.mdcPropertyMap,
              message = event.formattedMessage,
            )
          )
          workerDone.countDown()
        }
      }
    recordingAppender.context = loggerContext
    recordingAppender.start()
    val asyncAppender = AsyncAppender()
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
    loggerContext.reset()
  }

  @Test
  fun asyncAppenderKeepsThreadNameAndMdcOfCaller() {
    MDC.put("requestId", "1")
    logger.info { "async message" }

    val event = awaitEvent()
    assertNotEquals(callerThreadName, event.workerThreadName)
    assertEquals(callerThreadName, event.threadName)
    assertEquals(mapOf("requestId" to "1"), event.mdc)
    assertEquals("async message", event.message)
  }

  @Test
  fun changingCallerMdcAfterLoggingDoesNotAffectEvent() {
    MDC.put("requestId", "1")
    logger.info { "async message" }
    MDC.put("requestId", "2")
    MDC.put("userId", "3")

    assertEquals(mapOf("requestId" to "1"), awaitEvent().mdc)
  }

  @Test
  fun clearingCallerMdcAfterLoggingDoesNotAffectEvent() {
    MDC.put("requestId", "1")
    logger.info { "async message" }
    MDC.clear()

    assertEquals(mapOf("requestId" to "1"), awaitEvent().mdc)
  }

  @Test
  fun emptyCallerMdcStaysEmptyWhenWorkerThreadHasMdc() {
    logger.info { "async message" }

    assertEquals(emptyMap<String, String>(), awaitEvent().mdc)
  }

  /** Lets the worker thread read the event and waits until it is recorded. */
  private fun awaitEvent(): AppendedEvent {
    workerMayRead.countDown()
    assertTrue(workerDone.await(10, TimeUnit.SECONDS), "event was not appended")
    return appended.single()
  }

  private data class AppendedEvent(
    val workerThreadName: String,
    val threadName: String,
    val mdc: Map<String, String>,
    val message: String?,
  )
}
