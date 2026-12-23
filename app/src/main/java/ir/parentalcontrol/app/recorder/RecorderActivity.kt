package ir.parentalcontrol.app.recorder

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.Ui
import ir.parentalcontrol.app.util.applyDisplayNameToRecents
import ir.parentalcontrol.app.util.displayAppName
import ir.parentalcontrol.core.store.AesCipher
import ir.parentalcontrol.core.time.PersianDigits
import ir.parentalcontrol.core.time.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * ضبط صدای محیط به‌صورت «دستی و آشکار» والدین.
 *
 * حریم خصوصی:
 *  - فقط با لمس دکمه «شروع ضبط» فعال می‌شود؛ هیچ ضبط خودکار/پنهانی وجود ندارد.
 *  - فایل‌ها در filesDir/recordings با ارائهٔ AES-256-GCM و کلید AndroidKeyStore
 *    به‌صورت رمزگذاری‌شده (پسوند .enc) ذخیره می‌شوند و برای پخش، موقتاً در حافظهٔ
 *    خصوصی cache رمزگشایی می‌شوند؛ فضای خصوصی برنامه است و در حافظهٔ عمومی/گالری
 *    نوشته نمی‌شود (بدون MediaStore).
 *  - نام فایل شامل تاریخ و ساعت: rec_20261205_203015.enc
 */
class RecorderActivity : AppCompatActivity() {

    private var recorder: MediaRecorder? = null
    private var isRecording = false
    private var startedAt = 0L

    private var player: MediaPlayer? = null
    private var playingPath: String? = null
    private var recordingTemp: File? = null
    private var recordingStamp: String? = null
    private var playingTemp: File? = null

    private val timerHandler = Handler(Looper.getMainLooper())
    private val timerTick = object : Runnable {
        override fun run() {
            if (isRecording) {
                val elapsed = System.currentTimeMillis() - startedAt
                findViewById<TextView>(R.id.txtRecordStatus).text =
                    getString(R.string.recording_status, TimeUtil.formatDuration(elapsed))
                timerHandler.postDelayed(this, 1000)
            }
        }
    }

    private val micPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startRecording()
            else Ui.message(this, R.string.perm_mic_missing)
        }

    private lateinit var adapter: RecordingAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_recorder)

        adapter = RecordingAdapter(
            onPlay = { file -> togglePlay(file) },
            onDelete = { file -> confirmDelete(file) }
        )
        findViewById<RecyclerView>(R.id.recordingsList).apply {
            layoutManager = LinearLayoutManager(this@RecorderActivity)
            adapter = this@RecorderActivity.adapter
        }

        findViewById<Button>(R.id.btnToggleRecord).setOnClickListener { toggleRecording() }
        findViewById<Button>(R.id.btnRecBack).setOnClickListener { finish() }
        refreshList()
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
        findViewById<TextView>(R.id.txtRecAppName).text = displayAppName()
        ir.parentalcontrol.app.ui.ParentalAuth.GateGuard.enforce(this)
    }

    override fun onDestroy() {
        timerHandler.removeCallbacks(timerTick)
        stopPlayback()
        if (isRecording) stopRecording(silent = true)
        super.onDestroy()
    }

    // ---------- ضبط ----------

    private fun toggleRecording() {
        if (isRecording) {
            stopRecording(silent = false)
        } else {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) startRecording() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun recordingsDir(): File =
        File(filesDir, "recordings").apply { mkdirs() }

    private fun startRecording() {
        if (isRecording) return
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        // ضبط ابتدا در فایل موقت خصوصی انجام و بلافاصله پس از توقف با AES-256-GCM رمزگذاری می‌شود
        cacheDir.listFiles { f -> f.isFile && (f.name.startsWith("rec_") || f.name.startsWith("play_")) }
            ?.forEach { it.delete() }
        val file = File(cacheDir, "rec_$stamp.m4a")
        try {
            val rec = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioEncodingBitRate(64_000)
            rec.setAudioSamplingRate(44_100)
            rec.setOutputFile(file.absolutePath)
            rec.prepare()
            rec.start()

            recordingTemp = file
            recordingStamp = stamp
            recorder = rec
            isRecording = true
            startedAt = System.currentTimeMillis()
            // نمایش ادامه‌دار تا ضبط قابل‌اطمینان بماند
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

            findViewById<Button>(R.id.btnToggleRecord).text = getString(R.string.record_stop)
            findViewById<TextView>(R.id.txtRecordStatus).text =
                getString(R.string.recording_status, "۰ ثانیه")
            timerHandler.postDelayed(timerTick, 1000)
        } catch (e: Exception) {
            file.delete()
            recordingTemp = null
            recordingStamp = null
            Ui.message(this, R.string.record_failed)
        }
    }

    private fun stopRecording(silent: Boolean) {
        try {
            recorder?.stop()
        } catch (e: Exception) {
            // ضبط ناموفق/خالی: فایل ناقص حذف می‌شود
        }
        try {
            recorder?.release()
        } catch (e: Exception) {
            // نادیده
        }
        recorder = null
        isRecording = false
        timerHandler.removeCallbacks(timerTick)
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // رمزگذاری فایل موقت و ذخیره در فضای خصوصی با پسوند .enc (بدون نسخهٔ خام)
        val temp = recordingTemp
        val stamp = recordingStamp
        recordingTemp = null
        recordingStamp = null
        var saved = true
        if (temp != null) {
            try {
                if (temp.exists() && temp.length() > 0 && stamp != null) {
                    val encrypted = AesCipher.encrypt(temp.readBytes())
                    val out = File(recordingsDir(), "rec_$stamp.enc")
                    val tmpOut = File(recordingsDir(), "rec_$stamp.enc.tmp")
                    tmpOut.writeBytes(encrypted)
                    if (!tmpOut.renameTo(out)) {
                        out.writeBytes(encrypted)
                        tmpOut.delete()
                    }
                }
            } catch (e: Exception) {
                saved = false
            } finally {
                try {
                    temp.delete()
                } catch (e: Exception) {
                    // نادیده
                }
            }
        }
        findViewById<Button>(R.id.btnToggleRecord).text = getString(R.string.record_start)
        findViewById<TextView>(R.id.txtRecordStatus).text = getString(R.string.recorder_idle)
        if (!silent) {
            Ui.message(this, if (saved) R.string.record_saved else R.string.record_failed)
        }
        refreshList()
    }

    // ---------- پخش ----------

    private fun togglePlay(file: File) {
        if (playingPath == file.absolutePath) {
            stopPlayback()
            adapter.notifyPlayingChanged(null)
            return
        }
        stopPlayback()
        var temp: File? = null
        try {
            val plain = AesCipher.decrypt(file.readBytes())
            temp = File(cacheDir, "play_${System.nanoTime()}.m4a")
            temp.writeBytes(plain)
            val mp = MediaPlayer()
            mp.setDataSource(temp.absolutePath)
            mp.setOnCompletionListener {
                stopPlayback()
                adapter.notifyPlayingChanged(null)
            }
            mp.setOnErrorListener { _, _, _ ->
                stopPlayback()
                adapter.notifyPlayingChanged(null)
                true
            }
            mp.prepareAsync()
            mp.setOnPreparedListener { it.start() }
            player = mp
            playingTemp = temp
            playingPath = file.absolutePath
            adapter.notifyPlayingChanged(file.absolutePath)
        } catch (e: Exception) {
            try {
                temp?.delete()
            } catch (ignored: Exception) {
                // نادیده
            }
            Ui.message(this, R.string.play_failed)
        }
    }

    private fun stopPlayback() {
        try {
            player?.release()
        } catch (e: Exception) {
            // نادیده
        }
        player = null
        playingPath = null
        try {
            playingTemp?.delete()
        } catch (e: Exception) {
            // نادیده
        }
        playingTemp = null
    }

    // ---------- حذف ----------

    private fun confirmDelete(file: File) {
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.delete_rec_confirm)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        if (playingPath == file.absolutePath) stopPlayback()
                        file.delete()
                    }
                    refreshList()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---------- فهرست ----------

    private fun refreshList() {
        lifecycleScope.launch {
            val files = withContext(Dispatchers.IO) {
                migrateLegacyRecordings()
                recordingsDir().listFiles { f -> f.isFile && f.name.endsWith(".enc") }
                    ?.sortedByDescending { it.lastModified() }
                    ?: emptyList()
            }
            adapter.submit(files)
            findViewById<TextView>(R.id.txtEmptyRecordings).visibility =
                if (files.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        }
    }

    /** رمزگذاری یک‌بارهٔ ضبط‌های قدیمی (m4a خام) به فرمت رمزگذاری‌شدهٔ .enc */
    private fun migrateLegacyRecordings() {
        val dir = recordingsDir()
        dir.listFiles { f -> f.isFile && f.name.endsWith(".m4a") }?.forEach { legacy ->
            try {
                val out = File(dir, legacy.name.removeSuffix(".m4a") + ".enc")
                val tmp = File(dir, out.name + ".tmp")
                tmp.writeBytes(AesCipher.encrypt(legacy.readBytes()))
                if (tmp.renameTo(out)) legacy.delete() else tmp.delete()
            } catch (e: Exception) {
                // فایل خام/خراب دست‌نخورده می‌ماند تا در تلاش بعدی مهاجرت کند
            }
        }
        // پاک‌سازی فایل‌های موقت رمزگشایی/ضبط جامانده از اجرای قبلی
        cacheDir.listFiles { f ->
            f.isFile && (f.name.startsWith("play_") ||
                (f.name.startsWith("rec_") && f != recordingTemp))
        }?.forEach { it.delete() }
    }
}

/** ردیف یک فایل ضبط‌شده */
private class RecordingAdapter(
    val onPlay: (File) -> Unit,
    val onDelete: (File) -> Unit
) : RecyclerView.Adapter<RecordingAdapter.VH>() {

    private val items = mutableListOf<File>()
    private var playingPath: String? = null

    fun submit(files: List<File>) {
        items.clear()
        items.addAll(files)
        notifyDataSetChanged()
    }

    fun notifyPlayingChanged(path: String?) {
        playingPath = path
        notifyDataSetChanged()
    }

    class VH(view: android.view.View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.txtRecTitle)
        val sub: TextView = view.findViewById(R.id.txtRecSub)
        val play: Button = view.findViewById(R.id.btnRecPlay)
        val delete: Button = view.findViewById(R.id.btnRecDelete)
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): VH {
        val view = android.view.LayoutInflater.from(parent.context)
            .inflate(R.layout.item_recording, parent, false)
        return VH(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val file = items[position]
        val ctx = holder.itemView.context
        // تاریخ و ساعت از روی زمان فایل (نام فایل هم خودِ تاریخ را دارد)
        holder.title.text =
            "${TimeUtil.formatDateFa(TimeUtil.dayKey(file.lastModified()))} — " +
                TimeUtil.formatTime(file.lastModified())
        holder.sub.text = buildString {
            append(file.name.removeSuffix(".enc"))
            append(" • ")
            append(PersianDigits.of(file.length() / 1024))
            append(" KB")
        }
        val isPlaying = playingPath == file.absolutePath
        holder.play.text = ctx.getString(if (isPlaying) R.string.btn_stop_play else R.string.btn_play)
        holder.play.setOnClickListener { onPlay(file) }
        holder.delete.setOnClickListener { onDelete(file) }
    }
}
