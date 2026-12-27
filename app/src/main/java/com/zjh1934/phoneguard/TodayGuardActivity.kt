package com.zjh1934.phoneguard

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * G 项 / IA-DETAIL：今日守护小结二级页（从蓝球长按扇形菜单进），只读，一页到底。
 * 今日娱乐总时长、被拦次数、用掉的口令、琳琳今日留言汇总，全部读本地真实数据；
 * 留言下发未接前用 LinlinWords 的本地占位人话，不写假数据。
 */
class TodayGuardActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_today_guard)
        findViewById<TextView>(R.id.todayGuardBack).setOnClickListener { Haptic.tap(this); finish() }

        val minutes = UsageStatsReader.todayEntertainmentMinutes(this)
        findViewById<TextView>(R.id.todayGuardUsage).text = getString(
            R.string.today_guard_usage,
            if (minutes == null) getString(R.string.app_detail_need_permission) else UsageStatsReader.format(minutes),
        )
        findViewById<TextView>(R.id.todayGuardBlocks).text =
            getString(R.string.today_guard_blocks, todayBlockCount())
        findViewById<TextView>(R.id.todayGuardPasscodes).text =
            getString(R.string.today_guard_passcodes, todayUsedPasscodes())
        findViewById<TextView>(R.id.todayGuardWords).text =
            getString(R.string.today_guard_words, LinlinWords.read(this).text)
    }

    /** 今日被拦次数：守护层日志中今天的「拦截」行 */
    private fun todayBlockCount(): Int {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())
        val dir = File(filesDir, "logs")
        val files = dir.listFiles { f -> f.name == "guard-$day.log" } ?: return 0
        return files.sumOf { f ->
            runCatching { f.readLines().count { it.contains("拦截") } }.getOrDefault(0)
        }
    }

    /** 今日用掉的口令张数：口令匣中今天核销的条目 */
    private fun todayUsedPasscodes(): Int {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())
        return PasscodeVault.entries(this).count { e ->
            e.state == PasscodeVault.STATE_USED && SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(e.usedAt)) == day
        }
    }
}
