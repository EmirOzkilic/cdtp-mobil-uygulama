package com.cdtp.mobil.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cdtp.mobil.gorev.Direction
import com.cdtp.mobil.gorev.End
import com.cdtp.mobil.gorev.PhoneSigner
import com.cdtp.mobil.gorev.Record
import com.cdtp.mobil.gorev.RecordStore
import com.cdtp.mobil.gorev.SavedTest
import com.cdtp.mobil.gorev.Task
import com.cdtp.mobil.gorev.TaskRun
import com.cdtp.mobil.gorev.Verdict
import com.cdtp.mobil.robot.LinkState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Süren testin canlı değerleri. */
data class LiveTest(val task: Task, val direction: Direction?, val elapsedMs: Long = 0, val away: Double = 0.0, val stillMs: Long = 0)

/** Telefonda duran bir kayıt. */
data class Entry(val file: String, val test: SavedTest, val verdict: Verdict)

data class TestState(
    val task: Task = Task.BALANCE,
    val direction: Direction = Direction.FORWARD,
    val live: LiveTest? = null,
    /** En yeni önce. */
    val records: List<Entry> = emptyList(),
    /** Sonucu açık gösterilen kaydın dosya adı. */
    val open: String? = null,
    /** Dışarıdan seçilen dosyanın doğrulaması. */
    val checked: Verdict? = null,
    val error: String? = null,
)

/** Testi yürütür, değerlendirir ve imzalı kaydını saklar. Robota hiçbir şey göndermez. */
class TestViewModel(app: Application) : AndroidViewModel(app) {
    private val store = RecordStore(app)
    private val signer by lazy { PhoneSigner() }
    private val _state = MutableStateFlow(TestState())
    val state: StateFlow<TestState> = _state.asStateFlow()

    private var job: Job? = null
    private var run: TaskRun? = null
    private var startedAt = ""
    private var robot = ""
    private var simulated = false

    init {
        viewModelScope.launch {
            val records = withContext(Dispatchers.IO) { store.list().mapNotNull { name -> load(name) } }
            _state.update { s -> s.copy(records = s.records + records.filter { r -> s.records.none { it.file == r.file } }) }
        }
    }

    fun select(task: Task) = _state.update { it.copy(task = task) }
    fun select(direction: Direction) = _state.update { it.copy(direction = direction) }
    fun toggle(file: String) = _state.update { it.copy(open = file.takeIf { f -> f != it.open }) }

    fun start(camera: CameraViewModel, link: StateFlow<DashboardState>) {
        if (run != null) return
        camera.resetMeasurement()
        val s = _state.value
        val test = TaskRun(s.task, s.direction, now())
        run = test
        startedAt = OffsetDateTime.now().truncatedTo(ChronoUnit.MILLIS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        robot = link.value.address
        simulated = camera.simulator
        _state.update { it.copy(live = LiveTest(test.task, test.direction), open = null, checked = null, error = null) }
        // Hepsi ana iş parçacığında çalışır; TaskRun'a aynı anda iki yerden yazılmaz.
        job = viewModelScope.launch {
            launch {
                var last = camera.state.value.frameMs // sıfırlamadan önceki kare
                camera.state.collect { c ->
                    if (c.started && c.frameMs != last) {
                        last = c.frameMs
                        test.onFrame(now(), c.tracked, c.report, c.box)
                    }
                }
            }
            launch {
                var last = -1L
                link.collect { d ->
                    val t = (d.link as? LinkState.Live)?.last
                    if (t != null && t.seq != last) {
                        last = t.seq
                        test.onPacket(now(), t)
                    }
                }
            }
            while (true) {
                val now = now()
                val end = test.check(now)
                if (end != null) {
                    finish(end)
                    break
                }
                _state.update { it.copy(live = it.live?.copy(elapsedMs = test.elapsed(now), away = test.away, stillMs = test.stillFor(now))) }
                delay(100)
            }
        }
    }

    fun finish(end: End = End.USER) {
        val test = run ?: return
        run = null
        val result = test.finish(now(), end)
        job?.cancel()
        _state.update { it.copy(live = null) }
        viewModelScope.launch {
            try {
                val entry = withContext(Dispatchers.IO) {
                    val name = startedAt.replace(':', '-') + ".json"
                    store.save(name, Record.write(result, test.samples, startedAt, robot, simulated, signer))
                    checkNotNull(load(name))
                }
                _state.update { it.copy(records = listOf(entry) + it.records, open = entry.file) }
            } catch (e: Exception) {
                Log.e("Test", "kayıt yazılamadı", e)
                _state.update { it.copy(error = "Kayıt yazılamadı, test geçersiz: ${e.message}") }
            }
        }
    }

    private fun load(name: String): Entry? {
        val text = store.read(name)
        return Record.read(text)?.let { Entry(name, it, Record.verify(text, signer.publicKey)) }
    }

    /** Kaydı kullanıcının seçtiği yere kopyalar. */
    fun export(file: String, target: Uri) = io("Dosya kaydedilemedi") {
        val out = checkNotNull(getApplication<Application>().contentResolver.openOutputStream(target, "wt"))
        out.use { it.write(store.read(file).toByteArray()) }
    }

    fun verify(source: Uri) = io("Dosya okunamadı") {
        val input = checkNotNull(getApplication<Application>().contentResolver.openInputStream(source))
        val bytes = input.use { it.readUpTo(MAX_RECORD) }
        val verdict = if (bytes == null) Verdict.NOT_A_RECORD else Record.verify(bytes.decodeToString(), signer.publicKey)
        _state.update { it.copy(checked = verdict) }
    }

    private fun io(message: String, block: () -> Unit) {
        _state.update { it.copy(checked = null, error = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (e: Exception) {
                Log.w("Test", message, e)
                _state.update { it.copy(error = message) }
            }
        }
    }

    /** [max] bayttan büyükse null; yanlış seçilen dev bir dosya belleği doldurmasın. */
    private fun InputStream.readUpTo(max: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > max) return null
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    private companion object {
        const val MAX_RECORD = 8 * 1024 * 1024
    }
}
