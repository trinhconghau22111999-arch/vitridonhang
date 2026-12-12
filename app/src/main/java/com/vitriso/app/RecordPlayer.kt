package com.vitriso.app

import android.app.AlertDialog
import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/** Hộp nghe lại bản ghi âm cuộc gọi: phát / tạm dừng, thanh tua, thời gian. */
object RecordPlayer {

    private fun fmt(ms: Int): String {
        val s = ms / 1000
        return String.format("%02d:%02d", s / 60, s % 60)
    }

    fun show(ctx: Context, loc: String, title: String) {
        val uri = if (loc.startsWith("content://")) Uri.parse(loc) else Uri.fromFile(java.io.File(loc))
        val mp = MediaPlayer()
        try {
            mp.setDataSource(ctx, uri)
            mp.prepare()
        } catch (e: Exception) {
            try { mp.release() } catch (_: Exception) {}
            Toast.makeText(ctx, "Không mở được file ghi âm (có thể đã bị xóa)", Toast.LENGTH_LONG).show()
            return
        }
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        box.setPadding(dp(20), dp(16), dp(20), dp(8))
        val time = TextView(ctx)
        time.textSize = 18f
        time.gravity = Gravity.CENTER
        box.addView(time, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        val seek = SeekBar(ctx)
        seek.max = mp.duration
        box.addView(seek, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        val btn = Button(ctx)
        btn.text = "Phát"
        box.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val h = Handler(Looper.getMainLooper())
        var released = false
        val tick = object : Runnable {
            override fun run() {
                if (released) return
                val p = try { mp.currentPosition } catch (e: Exception) { 0 }
                if (!seek.isPressed) seek.progress = p
                time.text = fmt(p) + " / " + fmt(mp.duration)
                if (!mp.isPlaying && btn.text == "Tạm dừng") btn.text = "Phát"
                h.postDelayed(this, 300)
            }
        }
        btn.setOnClickListener {
            if (mp.isPlaying) {
                mp.pause()
                btn.text = "Phát"
            } else {
                mp.start()
                btn.text = "Tạm dừng"
            }
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) mp.seekTo(p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        mp.setOnCompletionListener {
            btn.text = "Phát"
            seek.progress = 0
            mp.seekTo(0)
        }
        time.text = fmt(0) + " / " + fmt(mp.duration)

        val dlg = AlertDialog.Builder(ctx)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("Đóng", null)
            .create()
        dlg.setOnDismissListener {
            released = true
            h.removeCallbacksAndMessages(null)
            try { mp.release() } catch (_: Exception) {}
        }
        dlg.show()
        h.post(tick)
        // tự phát luôn khi mở
        mp.start()
        btn.text = "Tạm dừng"
    }
}
