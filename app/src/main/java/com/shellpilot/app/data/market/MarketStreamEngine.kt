package com.shellpilot.app.data.market

import com.shellpilot.app.domain.model.MarketStreamMode
import com.shellpilot.app.domain.model.MarketTelemetrySnapshot
import com.shellpilot.app.domain.model.MarketTick
import com.shellpilot.app.domain.repository.MarketStreamSource
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * Low-latency, backpressure-aware financial tick ingestion service.
 * Uses a DROP_OLDEST SharedFlow + bounded ring buffer + conflated UI snapshot flush
 * so high-frequency bursts never block UI rendering or agent execution.
 */
class MarketStreamEngine(
  dispatcher: CoroutineDispatcher = Dispatchers.Default,
  private val ringCapacity: Int = 64,
  private val flushIntervalMs: Long = 200L,
  private val okHttpClient: OkHttpClient =
    OkHttpClient.Builder().pingInterval(15, TimeUnit.SECONDS).build(),
) : MarketStreamSource {

  private val scope = CoroutineScope(SupervisorJob() + dispatcher)
  private val sequenceCounter = AtomicLong(0L)
  private val ingestedCounter = AtomicLong(0L)
  private val droppedCounter = AtomicLong(0L)
  private val windowTickCounter = AtomicLong(0L)

  private val ringLock = Any()
  private val ringBuffer = ArrayDeque<MarketTick>(ringCapacity)
  private val latestBySymbol = LinkedHashMap<String, MarketTick>()

  private val ingressFlow =
    MutableSharedFlow<MarketTick>(
      replay = 0,
      extraBufferCapacity = 64,
      onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

  private val _telemetry = MutableStateFlow(MarketTelemetrySnapshot())
  override val telemetry: StateFlow<MarketTelemetrySnapshot> = _telemetry.asStateFlow()

  private var replayJob: Job? = null
  private var flushJob: Job? = null
  private var webSocket: WebSocket? = null
  private val basePrices =
    mutableMapOf(
      "BTC-USD" to 97420.00,
      "ETH-USD" to 3480.50,
      "SOL-USD" to 214.25,
      "SPY" to 604.10,
    )

  init {
    startConflatedConsumers()
  }

  override fun startReplayStream() {
    webSocket?.close(1000, "Switching to replay stream")
    webSocket = null
    replayJob?.cancel()
    _telemetry.value = _telemetry.value.copy(mode = MarketStreamMode.REPLAY_STREAM)

    replayJob =
      scope.launch {
        // Seed initial ticks immediately for instant workspace visibility
        basePrices.keys.forEach { symbol -> emitSyntheticTick(symbol) }
        flushSnapshot()
        while (isActive) {
          delay(450L)
          val symbol = basePrices.keys.elementAt(Random.nextInt(basePrices.size))
          emitSyntheticTick(symbol)
        }
      }
  }

  override fun connectWebSocket(wssUrl: String) {
    val cleanUrl = wssUrl.trim()
    if (!cleanUrl.startsWith("wss://") && !cleanUrl.startsWith("ws://")) return

    replayJob?.cancel()
    webSocket?.close(1000, "Reconnecting market feed")
    _telemetry.value = _telemetry.value.copy(mode = MarketStreamMode.LIVE_WSS)

    val request = Request.Builder().url(cleanUrl).build()
    webSocket =
      okHttpClient.newWebSocket(
        request,
        object : WebSocketListener() {
          override fun onMessage(webSocket: WebSocket, text: String) {
            parseJsonTick(text)?.let { ingestNonBlocking(it) }
          }

          override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            _telemetry.value = _telemetry.value.copy(mode = MarketStreamMode.DISCONNECTED)
          }
        },
      )
  }

  override fun pauseStream() {
    replayJob?.cancel()
    webSocket?.close(1000, "Paused")
    webSocket = null
    _telemetry.value = _telemetry.value.copy(mode = MarketStreamMode.PAUSED)
  }

  fun close() {
    replayJob?.cancel()
    flushJob?.cancel()
    webSocket?.close(1000, "Closed")
    webSocket = null
    kotlinx.coroutines.CoroutineScope(scope.coroutineContext).let {
      scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }
  }

  override fun injectBurst(tickCount: Int) {
    val symbols = basePrices.keys.toList()
    repeat(tickCount.coerceIn(1, 5000)) { idx ->
      val symbol = symbols[idx % symbols.size]
      emitSyntheticTick(symbol)
    }
    flushSnapshot()
  }

  fun ingestNonBlocking(tick: MarketTick) {
    ingestedCounter.incrementAndGet()
    windowTickCounter.incrementAndGet()
    synchronized(ringLock) {
      if (ringBuffer.size >= ringCapacity) {
        ringBuffer.removeFirst()
        droppedCounter.incrementAndGet()
      }
      ringBuffer.addLast(tick)
      latestBySymbol[tick.symbol] = tick
    }
    if (!ingressFlow.tryEmit(tick)) {
      droppedCounter.incrementAndGet()
    }
  }

  fun recentRingTicks(): List<MarketTick> = synchronized(ringLock) { ringBuffer.toList() }

  private fun emitSyntheticTick(symbol: String) {
    val current = basePrices[symbol] ?: 100.0
    val deltaBps = Random.nextDouble(-6.0, 6.0) / 10_000.0
    val nextPrice = ((current * (1.0 + deltaBps)) * 100.0).roundToInt() / 100.0
    basePrices[symbol] = nextPrice
    val halfSpread = (nextPrice * 0.00015).coerceAtLeast(0.01)
    val tick =
      MarketTick(
        symbol = symbol,
        price = nextPrice,
        bid = ((nextPrice - halfSpread) * 100.0).roundToInt() / 100.0,
        ask = ((nextPrice + halfSpread) * 100.0).roundToInt() / 100.0,
        volume = ((Random.nextDouble(0.2, 14.5)) * 100.0).roundToInt() / 100.0,
        sequence = sequenceCounter.incrementAndGet(),
        timestampMs = System.currentTimeMillis(),
      )
    ingestNonBlocking(tick)
  }

  private fun startConflatedConsumers() {
    scope.launch {
      ingressFlow.conflate().collect {
        // Consumed conflatedly to prevent downstream queue buildup
      }
    }

    flushJob?.cancel()
    flushJob =
      scope.launch {
        while (isActive) {
          delay(flushIntervalMs)
          flushSnapshot()
        }
      }
  }

  private fun flushSnapshot() {
    val ticksInWindow = windowTickCounter.getAndSet(0L)
    val ratePerSec = ((ticksInWindow * 1000.0) / flushIntervalMs.coerceAtLeast(1L)).roundToInt()
    val snapshotMap = synchronized(ringLock) { LinkedHashMap(latestBySymbol) }
    _telemetry.value =
      _telemetry.value.copy(
        latestBySymbol = snapshotMap,
        totalIngested = ingestedCounter.get(),
        droppedOrConflated = droppedCounter.get(),
        ticksPerSecond = ratePerSec,
      )
  }

  private fun parseJsonTick(json: String): MarketTick? {
    val symbol = Regex("\"symbol\"\\s*:\\s*\"([^\"]+)\"").find(json)?.groupValues?.get(1) ?: return null
    val price = Regex("\"price\"\\s*:\\s*([0-9.]+)").find(json)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
    val bid = Regex("\"bid\"\\s*:\\s*([0-9.]+)").find(json)?.groupValues?.get(1)?.toDoubleOrNull() ?: price
    val ask = Regex("\"ask\"\\s*:\\s*([0-9.]+)").find(json)?.groupValues?.get(1)?.toDoubleOrNull() ?: price
    val vol = Regex("\"vol\"\\s*:\\s*([0-9.]+)").find(json)?.groupValues?.get(1)?.toDoubleOrNull() ?: 1.0
    return MarketTick(
      symbol = symbol,
      price = price,
      bid = bid,
      ask = ask,
      volume = vol,
      sequence = sequenceCounter.incrementAndGet(),
      timestampMs = System.currentTimeMillis(),
    )
  }
}
