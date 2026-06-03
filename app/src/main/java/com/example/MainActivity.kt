package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.platform.testTag

class MainActivity : ComponentActivity() {
    private var tts: TextToSpeech? = null
    private var isTtsReady = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Robust Uncaught Exception Handler to catch any unexpected exceptions,
        // log them, persist them to SharedPreferences for on-screen diagnostics,
        // and restart MainActivity cleanly to preserve app state and prevent black/frozen screens/WindowManager leaks.
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val sw = java.io.StringWriter()
            val pw = java.io.PrintWriter(sw)
            throwable.printStackTrace(pw)
            val stackTraceString = sw.toString()
            
            android.util.Log.e("SanInTravel", "Uncaught exception on thread ${thread.name}", throwable)
            
            try {
                getSharedPreferences("crash_diagnostics_prefs", android.content.Context.MODE_PRIVATE)
                    .edit()
                    .putString("last_crash_log", "Thread: ${thread.name}\nException: ${throwable.javaClass.simpleName}\nMessage: ${throwable.localizedMessage}\n\nStacktrace:\n$stackTraceString")
                    .commit()
            } catch (ex: Exception) {
                ex.printStackTrace()
            }
            
            // Schedule a clean restart using the AlarmManager after a 150ms delay.
            // This is the absolute industry-standard golden pattern to avoid the unrecoverable InputDispatcher broken channel error,
            // as it allows the Android OS WindowManager and ActivityManager to completely dispose of the crashing process's and old windows'
            // active sockets, input channels, and resources before a fresh process tries to bind to the screen.
            try {
                val intent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
                if (intent != null) {
                    val pendingIntent = android.app.PendingIntent.getActivity(
                        applicationContext,
                        51380, // Unique request code to avoid conflicts
                        intent,
                        android.app.PendingIntent.FLAG_CANCEL_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                    )
                    val alarmManager = getSystemService(android.content.Context.ALARM_SERVICE) as android.app.AlarmManager
                    alarmManager.set(
                        android.app.AlarmManager.RTC,
                        System.currentTimeMillis() + 150, // 150ms delay to give OS ample time for disposal
                        pendingIntent
                    )
                }
            } catch (ex: Exception) {
                android.util.Log.e("SanInTravel", "Failed to schedule self-restart", ex)
            }
            
            // Clean teardown instead of raw hard killing immediately on the crashing thread.
            // By requesting the activity to finish affinity if possible on the Main Looper, we let the ActivityManager close the UI thread's
            // active windows, input channels, and socket connection to the WindowManagerService first.
            try {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    try {
                        this@MainActivity.finishAffinity()
                    } catch (ex: Exception) {
                        // Ignore
                    }
                }
            } catch (ex: Exception) {
                // Ignore fall through
            }
            
            // Allow a tiny delay (100ms) for the WindowManager and Main Looper to process the finish signal and start tearing down sockets.
            try {
                Thread.sleep(100)
            } catch (e: InterruptedException) {
                // Ignore
            }
            
            // Terminate the process now so that the system immediately triggers the recycling of windows and channels.
            // Bypassing the default handler prevents the ugly 'App keeps stopping' OS dialogues and provides perfect, seamless self-healing.
            android.os.Process.killProcess(android.os.Process.myPid())
            System.exit(10)
        }

        enableEdgeToEdge()

        // Initialize Text To Speech Offline engine for Japanese, wrapped in a try-catch for extreme robustness
        try {
            tts = TextToSpeech(this) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    try {
                        val ttsLang = tts?.setLanguage(Locale.JAPANESE)
                        if (ttsLang == TextToSpeech.LANG_MISSING_DATA || ttsLang == TextToSpeech.LANG_NOT_SUPPORTED) {
                            tts?.language = Locale.JAPAN
                        }
                        runOnUiThread {
                            isTtsReady.value = true
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        val sharedPrefs = getSharedPreferences("crash_diagnostics_prefs", android.content.Context.MODE_PRIVATE)
        val savedCrashLog = sharedPrefs.getString("last_crash_log", null)

        setContent {
            val crashLogState = remember { mutableStateOf(savedCrashLog) }
            SanInTravelTheme {
                SanInTravelApp(
                    isTtsReady = isTtsReady.value,
                    onSpeak = { text -> playTts(text) },
                    savedCrashLog = crashLogState.value,
                    onDismissCrashLog = {
                        try {
                            sharedPrefs.edit().remove("last_crash_log").apply()
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                        crashLogState.value = null
                    }
                )
            }
        }
    }

    private fun playTts(text: String) {
        if (isTtsReady.value) {
            try {
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "SanInTtsId")
            } catch (e: Exception) {
                e.printStackTrace()
                Toast.makeText(this, "語音播放失敗: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(this, "語音引擎正在初始化...", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        try {
            tts?.stop()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        try {
            tts?.shutdown()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        super.onDestroy()
    }
}

// Data Structures
data class TimelineItem(
    val time: String,
    val cnDescription: String,
    val jpTranslation: String? = null,
    val copyText: String? = null,
    val address: String? = null,
    val phone: String? = null,
    val website: String? = null
)

data class DayItinerary(
    val dayNumber: Int,
    val date: String,
    val title: String,
    val stayName: String,
    val stayJp: String,
    val timeline: List<TimelineItem>
)

data class FoodKeyword(
    val category: String,
    val name: String,
    val translation: String,
    val subtitle: String
)

data class ExploreSpot(
    val category: String, // "景點", "園區", "食物", "小吃"
    val region: String, // "城崎/但馬", "鳥取/砂丘", "境港/米子", "松江/出雲"
    val name: String,
    val jpName: String,
    val desc: String,
    val address: String = "",
    val phone: String = "",
    val website: String = "",
    val alternativeNote: String = "" // Special fallback suggestion when shops are closed
)

data class WeatherInfo(
    val temp: Float,
    val windspeed: Float,
    val weathercode: Int,
    val isDay: Boolean,
    val locationName: String
)

enum class ThemePreset(
    val id: String,
    val displayName: String,
    val background: Color,
    val cardBg: Color,
    val cardBorder: Color,
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accentBlue: Color,
    val accentLightBlue: Color,
    val accentPaleBlue: Color,
    val emergencyAccent: Color,
    val emergencyBg: Color
) {
    SLEEK_MIDNIGHT(
        id = "sleek_midnight",
        displayName = "曜石極黑 (Midnight)",
        background = Color(0xFF111318),
        cardBg = Color(0xFF1D2024),
        cardBorder = Color(0xFF2E3135),
        outline = Color(0xFF44474E),
        textPrimary = Color(0xFFE2E2E6),
        textSecondary = Color(0xFF909094),
        accentBlue = Color(0xFFA8C7FF),
        accentLightBlue = Color(0xFF7FCFFF),
        accentPaleBlue = Color(0xFFD0E4FF),
        emergencyAccent = Color(0xFFF2B8B5),
        emergencyBg = Color(0xFF23262B)
    ),
    SAKURA_DUSK(
        id = "sakura_dusk",
        displayName = "出石櫻暮 (Sakura)",
        background = Color(0xFF201316),
        cardBg = Color(0xFF2D1E22),
        cardBorder = Color(0xFF452F35),
        outline = Color(0xFF5D3E47),
        textPrimary = Color(0xFFF1E6E9),
        textSecondary = Color(0xFFA89196),
        accentBlue = Color(0xFFFFB0C4),
        accentLightBlue = Color(0xFFFFC5D4),
        accentPaleBlue = Color(0xFFFFD9E2),
        emergencyAccent = Color(0xFFFFA4A2),
        emergencyBg = Color(0xFF2C161A)
    ),
    WARM_IZAKAYA(
        id = "warm_izakaya",
        displayName = "居酒暖燈 (Izakaya)",
        background = Color(0xFF191410),
        cardBg = Color(0xFF261F1A),
        cardBorder = Color(0xFF3B3028),
        outline = Color(0xFF4F4136),
        textPrimary = Color(0xFFF1E6DF),
        textSecondary = Color(0xFFA5968E),
        accentBlue = Color(0xFFFFB74D),
        accentLightBlue = Color(0xFFFFCC80),
        accentPaleBlue = Color(0xFFFFE0B2),
        emergencyAccent = Color(0xFFFFA472),
        emergencyBg = Color(0xFF2A1C14)
    ),
    FOREST_DAISEN(
        id = "forest_daisen",
        displayName = "大山翠林 (Forest)",
        background = Color(0xFF0F1411),
        cardBg = Color(0xFF1B221E),
        cardBorder = Color(0xFF2C3831),
        outline = Color(0xFF3E4F45),
        textPrimary = Color(0xFFE3EDE6),
        textSecondary = Color(0xFF91A69A),
        accentBlue = Color(0xFF81C784),
        accentLightBlue = Color(0xFFA5D6A7),
        accentPaleBlue = Color(0xFFC8E6C9),
        emergencyAccent = Color(0xFFFFD54F),
        emergencyBg = Color(0xFF1A211D)
    )
}

data class SurvivalCard(
    val title: String,
    val description: String,
    val translation: String,
    val category: String = "緊急"
)

// Main Theme Colors for "Sleek Interface" Theme with dynamic multi-theme capability
object TravelTheme {
    var activeTheme by mutableStateOf(ThemePreset.SLEEK_MIDNIGHT)

    val Background: Color get() = activeTheme.background
    val CardBg: Color get() = activeTheme.cardBg
    val CardBorder: Color get() = activeTheme.cardBorder
    val OutlineColor: Color get() = activeTheme.outline
    val TextPrimary: Color get() = activeTheme.textPrimary
    val TextSecondary: Color get() = activeTheme.textSecondary
    val AccentBlue: Color get() = activeTheme.accentBlue
    val AccentLightBlue: Color get() = activeTheme.accentLightBlue
    val AccentPaleBlue: Color get() = activeTheme.accentPaleBlue
    val EmergencyAccent: Color get() = activeTheme.emergencyAccent
    val EmergencyBg: Color get() = activeTheme.emergencyBg
    val AccentGold = Color(0xFFFBBF24) // Golden accents
    val AccentOrange = Color(0xFFE07A5F) // Warm premium orange accent for warning scenarios
}

@Composable
fun SanInTravelTheme(content: @Composable () -> Unit) {
    val sleekColorScheme = darkColorScheme(
        primary = TravelTheme.AccentBlue,
        onPrimary = Color(0xFF002F64),
        primaryContainer = TravelTheme.AccentPaleBlue,
        onPrimaryContainer = Color(0xFF001D41),
        secondary = TravelTheme.AccentLightBlue,
        background = TravelTheme.Background,
        surface = TravelTheme.CardBg,
        onBackground = TravelTheme.TextPrimary,
        onSurface = TravelTheme.TextPrimary,
        outline = TravelTheme.OutlineColor
    )
    MaterialTheme(
        colorScheme = sleekColorScheme,
        content = content
    )
}

@Composable
fun SanInTravelApp(
    isTtsReady: Boolean,
    onSpeak: (String) -> Unit,
    savedCrashLog: String? = null,
    onDismissCrashLog: () -> Unit = {}
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(0) }
    var expandedDay by remember { mutableStateOf<Int?>(4) } // Default expand Day 4 to highlight Tottori / Super Hotel content
    var activeFullscreenSurvival by remember { mutableStateOf<SurvivalCard?>(null) }

    // Live clock states to represent Japan and Taiwan times side-by-side
    var japanTime by remember { mutableStateOf("") }
    var taiwanTime by remember { mutableStateOf("") }

    // Favorites/Starred States
    var starredDays by remember { mutableStateOf(setOf<Int>()) }
    var starredFoods by remember { mutableStateOf(setOf<String>()) }
    var starredCards by remember { mutableStateOf(setOf<String>()) }

    // Custom Survival Cards Created offline by user
    var customSurvivalCards by remember { mutableStateOf(listOf<SurvivalCard>()) }

    // Crash Diagnostics Dialog
    if (!savedCrashLog.isNullOrEmpty()) {
        AlertDialog(
            onDismissRequest = onDismissCrashLog,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("⚠️ 系統自愈與錯誤回報資訊", fontWeight = FontWeight.Black, color = TravelTheme.EmergencyAccent)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "偵測到上一次應用程式可能發生了異常，系統已自動自愈重啟。\n請將以下詳細錯誤記錄截圖提供給開發者：",
                        color = TravelTheme.TextPrimary,
                        fontSize = 12.sp
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .background(Color.Black.copy(alpha = 0.2f))
                            .border(1.dp, TravelTheme.CardBorder, RoundedCornerShape(8.dp))
                            .padding(8.dp)
                    ) {
                        LazyColumn {
                            item {
                                Text(
                                    text = savedCrashLog,
                                    color = TravelTheme.TextSecondary,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 14.sp
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = onDismissCrashLog,
                    colors = ButtonDefaults.buttonColors(containerColor = TravelTheme.AccentBlue)
                ) {
                    Text("關閉並清除記錄", color = Color(0xFF002F64), fontWeight = FontWeight.Bold)
                }
            },
            containerColor = TravelTheme.CardBg,
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
        )
    }

    // Keep clocks updated
    LaunchedEffect(Unit) {
        while (true) {
            val date = Date()
            val jpFormat = SimpleDateFormat("HH:mm:ss", Locale.CHINESE).apply {
                timeZone = TimeZone.getTimeZone("Asia/Tokyo")
            }
            val twFormat = SimpleDateFormat("HH:mm:ss", Locale.CHINESE).apply {
                timeZone = TimeZone.getTimeZone("Asia/Taipei")
            }
            japanTime = jpFormat.format(date)
            taiwanTime = twFormat.format(date)
            delay(1000)
        }
    }

    // Copy to Clipboard Utility
    val copyToClipboard: (String, String) -> Unit = { text, label ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, "已複製: $text", Toast.LENGTH_SHORT).show()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = TravelTheme.Background,
        bottomBar = {
            NavigationBar(
                containerColor = TravelTheme.CardBg,
                tonalElevation = 8.dp,
                modifier = Modifier.border(width = 1.dp, color = TravelTheme.CardBorder, shape = RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp))
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Text("🗺️", fontSize = 20.sp) },
                    label = { Text("行程", fontWeight = FontWeight.Bold, fontSize = 10.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF002F64),
                        unselectedIconColor = TravelTheme.TextSecondary,
                        selectedTextColor = TravelTheme.AccentPaleBlue,
                        unselectedTextColor = TravelTheme.TextSecondary,
                        indicatorColor = TravelTheme.AccentPaleBlue
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Text("📍", fontSize = 20.sp) },
                    label = { Text("探索", fontWeight = FontWeight.Bold, fontSize = 10.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF002F64),
                        unselectedIconColor = TravelTheme.TextSecondary,
                        selectedTextColor = TravelTheme.AccentPaleBlue,
                        unselectedTextColor = TravelTheme.TextSecondary,
                        indicatorColor = TravelTheme.AccentPaleBlue
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Text("📋", fontSize = 20.sp) },
                    label = { Text("關鍵字", fontWeight = FontWeight.Bold, fontSize = 10.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF002F64),
                        unselectedIconColor = TravelTheme.TextSecondary,
                        selectedTextColor = TravelTheme.AccentPaleBlue,
                        unselectedTextColor = TravelTheme.TextSecondary,
                        indicatorColor = TravelTheme.AccentPaleBlue
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Text("🆘", fontSize = 20.sp) },
                    label = { Text("字卡", fontWeight = FontWeight.Bold, fontSize = 10.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF002F64),
                        unselectedIconColor = TravelTheme.TextSecondary,
                        selectedTextColor = TravelTheme.AccentPaleBlue,
                        unselectedTextColor = TravelTheme.TextSecondary,
                        indicatorColor = TravelTheme.AccentPaleBlue
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Text("⚙️", fontSize = 20.sp) },
                    label = { Text("工具", fontWeight = FontWeight.Bold, fontSize = 10.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF002F64),
                        unselectedIconColor = TravelTheme.TextSecondary,
                        selectedTextColor = TravelTheme.AccentPaleBlue,
                        unselectedTextColor = TravelTheme.TextSecondary,
                        indicatorColor = TravelTheme.AccentPaleBlue
                    )
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            // Elegant Visual App Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TravelTheme.Background)
                    .padding(top = 24.dp, start = 18.dp, end = 18.dp, bottom = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "山陰生存手冊",
                            color = TravelTheme.AccentBlue,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.5).sp
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "SAN'IN SURVIVAL GUIDE • OFFLINE V1.1",
                            color = TravelTheme.TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp
                        )
                    }

                    // Theme preset name pill and geometric icon
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            onClick = { selectedTab = 4 },
                            shape = RoundedCornerShape(12.dp),
                            color = TravelTheme.CardBg,
                            border = BorderStroke(1.dp, TravelTheme.OutlineColor)
                        ) {
                            Text(
                                text = TravelTheme.activeTheme.displayName.substringAfter("(").substringBefore(")"),
                                color = TravelTheme.AccentBlue,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(TravelTheme.CardBg)
                                .border(1.dp, TravelTheme.OutlineColor, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("◈", color = TravelTheme.AccentBlue, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // The Dual-Clock styled as a sleek, integrated capsule
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(TravelTheme.CardBg)
                        .border(1.dp, TravelTheme.OutlineColor, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("🇯🇵 東京", color = TravelTheme.AccentBlue, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(japanTime.ifEmpty { "00:00:00" }, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(12.dp)
                            .background(TravelTheme.OutlineColor)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("🇹🇼 台北", color = TravelTheme.TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(taiwanTime.ifEmpty { "00:00:00" }, color = TravelTheme.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Normal, fontFamily = FontFamily.Monospace)
                    }
                }
            }

            // Central content depending on active Tab
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
            ) {
                when (selectedTab) {
                    0 -> ItineraryTabContent(
                        expandedDay = expandedDay,
                        onDayClick = { day ->
                            expandedDay = if (expandedDay == day) null else day
                        },
                        onCopy = copyToClipboard,
                        onSpeak = onSpeak,
                        starredDays = starredDays,
                        onToggleStarDay = { d ->
                            starredDays = if (starredDays.contains(d)) starredDays - d else starredDays + d
                        }
                    )
                    1 -> ExploreTabContent(
                        onCopy = copyToClipboard,
                        onSpeak = onSpeak
                    )
                    2 -> FoodKeywordsTabContent(
                        onCopy = copyToClipboard,
                        onSpeak = onSpeak,
                        starredFoods = starredFoods,
                        onToggleStarFood = { f ->
                            starredFoods = if (starredFoods.contains(f)) starredFoods - f else starredFoods + f
                        }
                    )
                    3 -> SurvivalCardsTabContent(
                        customSurvivalCards = customSurvivalCards,
                        onCardSelect = { card -> activeFullscreenSurvival = card },
                        starredCards = starredCards,
                        onToggleStarCard = { c ->
                            starredCards = if (starredCards.contains(c)) starredCards - c else starredCards + c
                        },
                        onAddCustomCard = { newCard ->
                            customSurvivalCards = customSurvivalCards + newCard
                        }
                    )
                    4 -> TravelToolsTabContent(
                        currentTheme = TravelTheme.activeTheme,
                        onThemeChange = { TravelTheme.activeTheme = it },
                        onCopy = copyToClipboard
                    )
                }
            }
        }

        // Expanded full-screen visual dialog overlay for Japanese survival cards
        activeFullscreenSurvival?.let { card ->
            val dialogContext = LocalContext.current
            Dialog(
                onDismissRequest = { activeFullscreenSurvival = null },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    dismissOnBackPress = true,
                    dismissOnClickOutside = true
                )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(TravelTheme.Background)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // Close top right button
                    IconButton(
                        onClick = { activeFullscreenSurvival = null },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 16.dp, end = 16.dp)
                            .background(Color.White.copy(alpha = 0.05f), CircleShape)
                            .border(1.dp, TravelTheme.OutlineColor, CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "關閉全螢幕",
                            tint = Color.White
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = TravelTheme.EmergencyAccent.copy(alpha = 0.15f),
                            border = BorderStroke(1.dp, TravelTheme.EmergencyAccent),
                            modifier = Modifier.padding(bottom = 16.dp)
                        ) {
                            Text(
                                text = "求生大字模式 · " + card.title,
                                color = TravelTheme.EmergencyAccent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }

                        Text(
                            text = card.description,
                            color = TravelTheme.TextPrimary,
                            fontSize = 18.sp,
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(bottom = 32.dp)
                        )

                        // Gigantic Japanese speech text to present to Japanese people
                        Card(
                            colors = CardDefaults.cardColors(containerColor = TravelTheme.CardBg),
                            border = BorderStroke(2.dp, TravelTheme.AccentBlue),
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = card.translation,
                                    color = TravelTheme.AccentBlue,
                                    fontSize = 32.sp,
                                    lineHeight = 44.sp,
                                    textAlign = TextAlign.Center,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(40.dp))

                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                        ) {
                            // Primary Speak/Pronounce Action (Large high-contrast button)
                            Button(
                                onClick = { onSpeak(card.translation) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = TravelTheme.AccentBlue,
                                    contentColor = Color(0xFF002F64)
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("📢", fontSize = 16.sp)
                                    Text("播放語音 (Play Audio)", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                // Secondary Copy Card text
                                Button(
                                    onClick = { copyToClipboard(card.translation, card.title) },
                                    colors = ButtonDefaults.buttonColors(containerColor = TravelTheme.CardBg),
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, TravelTheme.OutlineColor),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        CustomCopyIcon(color = Color.White, modifier = Modifier.size(13.dp))
                                        Text("複製", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                // Secondary Web Search
                                Button(
                                    onClick = {
                                        try {
                                            val searchUrl = "https://www.google.com/search?q=" + java.net.URLEncoder.encode(card.translation, "UTF-8")
                                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(searchUrl))
                                            dialogContext.startActivity(intent.apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) })
                                        } catch (e: Exception) {
                                            copyToClipboard(card.translation, card.title)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = TravelTheme.CardBg),
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, TravelTheme.OutlineColor),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text("🌐", fontSize = 13.sp)
                                        Text("搜尋", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))
                        Text(
                            text = "💡 請直接將本畫面出示給工作人員/司機看，或點擊語音播放",
                            color = TravelTheme.TextSecondary,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
            }
        }
    }
}

          @Composable
fun ItineraryTabContent(
    expandedDay: Int?,
    onDayClick: (Int) -> Unit,
    onCopy: (String, String) -> Unit,
    onSpeak: (String) -> Unit,
    starredDays: Set<Int>,
    onToggleStarDay: (Int) -> Unit
) {
    val context = LocalContext.current
    var filterStarredOnly by remember { mutableStateOf(false) }

    val filteredDays = DaysList.filter { !filterStarredOnly || starredDays.contains(it.dayNumber) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (filterStarredOnly) "⭐ 已收藏的行程" else "🗺️ 天數快速跳轉列表",
                color = TravelTheme.TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )

            // Star Filter Chip
            Surface(
                onClick = { filterStarredOnly = !filterStarredOnly },
                shape = RoundedCornerShape(12.dp),
                color = if (filterStarredOnly) TravelTheme.AccentGold.copy(alpha = 0.15f) else Color.Transparent,
                border = BorderStroke(1.dp, if (filterStarredOnly) TravelTheme.AccentGold else TravelTheme.OutlineColor),
                modifier = Modifier.height(26.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 10.dp)
                ) {
                    Text(if (filterStarredOnly) "★" else "☆", color = if (filterStarredOnly) TravelTheme.AccentGold else TravelTheme.TextSecondary, fontSize = 11.sp)
                    Text("僅看收藏天數", color = if (filterStarredOnly) TravelTheme.AccentGold else TravelTheme.TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Horizontal Scroll Day Bar styled exactly like Sleek Interface Design nav
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filteredDays) { day ->
                val isSelected = expandedDay == day.dayNumber
                val hasStar = starredDays.contains(day.dayNumber)
                Surface(
                    onClick = { onDayClick(day.dayNumber) },
                    shape = RoundedCornerShape(20.dp),
                    color = if (isSelected) TravelTheme.AccentBlue else TravelTheme.CardBg,
                    border = BorderStroke(1.dp, if (isSelected) TravelTheme.AccentBlue else TravelTheme.OutlineColor),
                    modifier = Modifier.height(36.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "Day ${day.dayNumber}",
                            color = if (isSelected) Color(0xFF002F64) else TravelTheme.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (hasStar) {
                            Text("★", color = if (isSelected) Color(0xFF002F64) else TravelTheme.AccentGold, fontSize = 10.sp)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(2.dp))

        if (filteredDays.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("☆", fontSize = 48.sp, color = TravelTheme.TextSecondary)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("目前沒有已收藏的天數行程", color = TravelTheme.TextSecondary, fontSize = 14.sp)
                    Text("您可以點擊行程右側的星星進行標記收藏", color = TravelTheme.TextSecondary.copy(alpha = 0.7f), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filteredDays) { day ->
                    val isExpanded = expandedDay == day.dayNumber
                    val rotationAngle by animateFloatAsState(
                        targetValue = if (isExpanded) 180f else 0f,
                        animationSpec = spring()
                    )
                    val isStarred = starredDays.contains(day.dayNumber)

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = TravelTheme.CardBg
                        ),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isExpanded) TravelTheme.OutlineColor else TravelTheme.CardBorder
                        ),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            // Header Clickable Part
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onDayClick(day.dayNumber) }
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(TravelTheme.Background)
                                            .border(1.dp, TravelTheme.OutlineColor, RoundedCornerShape(12.dp))
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                text = "DAY",
                                                color = TravelTheme.TextSecondary,
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                            Text(
                                                text = day.dayNumber.toString(),
                                                color = Color.White,
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Black
                                            )
                                        }
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = day.date,
                                                color = TravelTheme.AccentLightBlue,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(end = 6.dp)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .background(TravelTheme.Background, RoundedCornerShape(4.dp))
                                                    .border(1.dp, TravelTheme.OutlineColor, RoundedCornerShape(4.dp))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = "🏨住：" + day.stayName.substringBefore(" ("),
                                                    color = TravelTheme.AccentBlue,
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = day.title,
                                            color = Color.White,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                // Collapsible Indicators + Star star toggle (Spacious layout)
                                 Row(
                                     verticalAlignment = Alignment.CenterVertically,
                                     horizontalArrangement = Arrangement.spacedBy(14.dp),
                                     modifier = Modifier.padding(start = 12.dp)
                                 ) {
                                     // Star Toggle
                                     IconButton(
                                         onClick = { onToggleStarDay(day.dayNumber) },
                                         modifier = Modifier
                                             .size(40.dp)
                                             .background(Color.White.copy(alpha = 0.06f), CircleShape)
                                             .border(1.5.dp, if (isStarred) TravelTheme.AccentGold else TravelTheme.OutlineColor, CircleShape)
                                     ) {
                                         Text(
                                             text = if (isStarred) "★" else "☆",
                                             color = if (isStarred) TravelTheme.AccentGold else TravelTheme.TextSecondary,
                                             fontSize = 16.sp
                                         )
                                     }

                                     // Copy Stay Address Button
                                     IconButton(
                                         onClick = { onCopy(day.stayJp, "住宿地址已複製") },
                                         modifier = Modifier
                                             .size(40.dp)
                                             .background(Color.White.copy(alpha = 0.06f), CircleShape)
                                             .border(1.5.dp, TravelTheme.OutlineColor, CircleShape)
                                     ) {
                                         CustomCopyIcon(color = TravelTheme.AccentBlue, modifier = Modifier.size(15.dp))
                                     }

                                     // Share Day Itinerary Button (Rich Connected Action)
                                     IconButton(
                                         onClick = {
                                             val shareText = StringBuilder().apply {
                                                 append("【山陰旅遊行程 - DAY ${day.dayNumber}】\n")
                                                 append("日期：${day.date}\n")
                                                 append("行程主題：${day.title}\n")
                                                 append("本日住宿：${day.stayName} (${day.stayJp})\n\n")
                                                 append("■ 時間安排：\n")
                                                 day.timeline.forEach { item ->
                                                     append("• ${item.time} - ${item.cnDescription}")
                                                     if (!item.jpTranslation.isNullOrBlank()) {
                                                         append(" (${item.jpTranslation})")
                                                     }
                                                     append("\n")
                                                 }
                                                 append("\n由山陰旅遊生存App提供分享 ✈️")
                                             }.toString()

                                             try {
                                                 val sendIntent = android.content.Intent().apply {
                                                     action = android.content.Intent.ACTION_SEND
                                                     putExtra(android.content.Intent.EXTRA_TEXT, shareText)
                                                     type = "text/plain"
                                                 }
                                                 val shareIntent = android.content.Intent.createChooser(sendIntent, "分享 DAY ${day.dayNumber} 行程")
                                                 context.startActivity(shareIntent.apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) })
                                             } catch (e: Exception) {
                                                 onCopy(shareText, "行程詳情已複製至剪貼簿")
                                             }
                                         },
                                         modifier = Modifier
                                             .size(40.dp)
                                             .background(Color.White.copy(alpha = 0.06f), CircleShape)
                                             .border(1.5.dp, TravelTheme.OutlineColor, CircleShape)
                                     ) {
                                         Text("📤", fontSize = 14.sp)
                                     }
                                     Text(
                                         text = "▼",
                                         color = TravelTheme.TextSecondary,
                                         fontSize = 11.sp,
                                         modifier = Modifier
                                             .rotate(rotationAngle)
                                             .padding(4.dp)
                                     )
                                 }
                             }
                             
                             // Collapsible timeline body
                            if (isExpanded) {
                                HorizontalDivider(color = TravelTheme.CardBorder, thickness = 1.dp)

                                Column(
                                    modifier = Modifier
                                        .padding(16.dp)
                                        .fillMaxWidth()
                                ) {
                                    // Sub-header displaying stay keyword copying
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = TravelTheme.Background),
                                        border = BorderStroke(1.dp, TravelTheme.CardBorder),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 16.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text("🏨", fontSize = 18.sp)
                                                Column {
                                                    Text("住宿日文關鍵字", color = TravelTheme.TextSecondary, fontSize = 10.sp)
                                                    Text(day.stayJp, color = TravelTheme.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            Button(
                                                onClick = { onCopy(day.stayJp, "住宿") },
                                                colors = ButtonDefaults.buttonColors(containerColor = TravelTheme.CardBg),
                                                border = BorderStroke(1.dp, TravelTheme.OutlineColor),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                                modifier = Modifier.height(28.dp),
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    CustomCopyIcon(color = Color.White, modifier = Modifier.size(10.dp))
                                                    Text("複製", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                    }

                                    // Day's vertical timeline
                                    day.timeline.forEachIndexed { index, item ->
                                        TimelineRow(
                                            item = item,
                                            isLast = index == day.timeline.lastIndex,
                                            onCopy = onCopy,
                                            onSpeak = onSpeak
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TimelineRow(
    item: TimelineItem,
    isLast: Boolean,
    onCopy: (String, String) -> Unit,
    onSpeak: (String) -> Unit
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        // Vertical Timeline line & badge (bullet & line)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(22.dp)
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(TravelTheme.AccentBlue)
            )

            if (!isLast) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(1.dp)
                        .background(TravelTheme.OutlineColor)
                )
            } else {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }

        // Timeline description content
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp, end = 4.dp, bottom = 18.dp)
                .then(
                    if (item.address != null) {
                        Modifier.clickable {
                            try {
                                val query = "${item.copyText ?: item.jpTranslation ?: item.cnDescription} ${item.address}"
                                val geoUri = "geo:0,0?q=" + java.net.URLEncoder.encode(query, "UTF-8")
                                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(geoUri)).apply {
                                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(intent)
                            } catch (e: Exception) {
                                try {
                                    val query = "${item.copyText ?: item.jpTranslation ?: item.cnDescription} ${item.address}"
                                    val webMapsUrl = "https://www.google.com/maps/search/?api=1&query=" + java.net.URLEncoder.encode(query, "UTF-8")
                                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(webMapsUrl)).apply {
                                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                } catch (ex: Exception) {
                                    onCopy(item.address ?: "", "地圖地址已複製")
                                }
                            }
                        }
                    } else Modifier
                )
        ) {
            Text(
                text = item.time,
                color = TravelTheme.TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = item.cnDescription,
                    color = TravelTheme.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (item.address != null) {
                    Text(
                        text = "🗺️ 地圖",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(TravelTheme.AccentBlue)
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }

            item.jpTranslation?.let { jp ->
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.03f))
                        .border(1.dp, TravelTheme.CardBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = jp,
                        color = TravelTheme.AccentLightBlue,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Pronounce Button
                        IconButton(
                            onClick = { onSpeak(jp) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Text("📢", fontSize = 13.sp)
                        }

                        // Web Search Button (Connected Integration)
                        IconButton(
                            onClick = {
                                try {
                                    val searchUrl = "https://www.google.com/search?q=" + java.net.URLEncoder.encode(jp, "UTF-8")
                                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(searchUrl)).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
                                    context.startActivity(intent)
                                } catch (e: Exception) {
                                    onCopy(jp, "譯文已複製")
                                }
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Text("🌐", fontSize = 13.sp)
                        }

                        // Copy Button
                        IconButton(
                            onClick = { onCopy(item.copyText ?: jp, "行程關鍵詞") },
                            modifier = Modifier.size(32.dp)
                        ) {
                            CustomCopyIcon(color = Color.White, modifier = Modifier.size(13.dp))
                        }
                    }
                }
            }

            if (item.address != null || item.phone != null || item.website != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.02f))
                        .border(1.dp, TravelTheme.CardBorder.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item.address?.let { addr ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    try {
                                        // Attempt geo-URI launch first
                                        val geoUri = "geo:0,0?q=" + java.net.URLEncoder.encode(addr, "UTF-8")
                                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(geoUri)).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
                                        context.startActivity(intent)
                                    } catch (e: Exception) {
                                        try {
                                            // Fallback to launching Google Maps in Web Browser
                                            val webMapsUrl = "https://www.google.com/maps/search/?api=1&query=" + java.net.URLEncoder.encode(addr, "UTF-8")
                                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(webMapsUrl)).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
                                            context.startActivity(intent)
                                        } catch (ex: Exception) {
                                            onCopy(addr, "地圖地址已複製")
                                        }
                                    }
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("📍", fontSize = 12.sp)
                            Text(
                                text = addr,
                                color = TravelTheme.TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "地圖 ➔",
                                color = TravelTheme.AccentBlue,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    item.phone?.let { ph ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    try {
                                        val intent = android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:$ph")).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
                                        context.startActivity(intent)
                                    } catch (e: Exception) {
                                        onCopy(ph, "電話號碼已複製")
                                    }
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("📞", fontSize = 12.sp)
                            Text(
                                text = ph,
                                color = TravelTheme.TextSecondary,
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "撥打 ➔",
                                color = TravelTheme.AccentBlue,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    item.website?.let { web ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    try {
                                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(web)).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
                                        context.startActivity(intent)
                                    } catch (e: Exception) {
                                        onCopy(web, "官網網址已複製")
                                    }
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("🌐", fontSize = 12.sp)
                            Text(
                                text = web.substringAfter("https://").substringAfter("http://").removeSuffix("/"),
                                color = TravelTheme.TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "官網 ➔",
                                color = TravelTheme.AccentBlue,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

// Tab 2: Food Keywords Directory
@Composable
fun FoodKeywordsTabContent(
    onCopy: (String, String) -> Unit,
    onSpeak: (String) -> Unit,
    starredFoods: Set<String>,
    onToggleStarFood: (String) -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var filterStarredOnly by remember { mutableStateOf(false) }

    // Filter Food List by Search Query & Star
    val filteredKeywords = FoodKeywords.filter { keyword ->
        val matchesSearch = keyword.name.contains(searchQuery, ignoreCase = true) ||
                keyword.subtitle.contains(searchQuery, ignoreCase = true) ||
                keyword.translation.contains(searchQuery, ignoreCase = true)
        val matchesStar = !filterStarredOnly || starredFoods.contains(keyword.name)
        matchesSearch && matchesStar
    }

    val categories = filteredKeywords.groupBy { it.category }

    Column(modifier = Modifier.fillMaxSize()) {
        // Search & Star Toggle Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("搜尋美食店家或內容...", color = TravelTheme.TextSecondary, fontSize = 13.sp) },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = TravelTheme.TextPrimary,
                    focusedContainerColor = TravelTheme.CardBg,
                    unfocusedContainerColor = TravelTheme.CardBg,
                    disabledContainerColor = TravelTheme.CardBg,
                    cursorColor = TravelTheme.AccentBlue,
                    focusedIndicatorColor = TravelTheme.AccentBlue,
                    unfocusedIndicatorColor = TravelTheme.CardBorder
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .border(1.dp, TravelTheme.CardBorder, RoundedCornerShape(12.dp))
            )

            // Star Filter Chip
            Surface(
                onClick = { filterStarredOnly = !filterStarredOnly },
                shape = RoundedCornerShape(12.dp),
                color = if (filterStarredOnly) TravelTheme.AccentGold.copy(alpha = 0.15f) else TravelTheme.CardBg,
                border = BorderStroke(1.dp, if (filterStarredOnly) TravelTheme.AccentGold else TravelTheme.OutlineColor),
                modifier = Modifier.height(48.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Text(
                        text = if (filterStarredOnly) "★" else "☆",
                        color = if (filterStarredOnly) TravelTheme.AccentGold else TravelTheme.TextSecondary,
                        fontSize = 15.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (categories.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🍜", fontSize = 48.sp)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("找不到符合的美食關鍵字", color = TravelTheme.TextSecondary, fontSize = 14.sp)
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.weight(1f)
            ) {
                categories.forEach { (category, keywords) ->
                    item {
                        Text(
                            text = "◆ " + category,
                            color = TravelTheme.AccentLightBlue,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                        )

                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            keywords.forEach { keyword ->
                                val isStarred = starredFoods.contains(keyword.name)
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = TravelTheme.CardBg),
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.dp, TravelTheme.CardBorder)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = keyword.name,
                                                    color = Color.White,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                // Star Toggle sticker
                                                Text(
                                                    text = if (isStarred) "★" else "☆",
                                                    color = if (isStarred) TravelTheme.AccentGold else TravelTheme.TextSecondary.copy(alpha = 0.5f),
                                                    fontSize = 13.sp,
                                                    modifier = Modifier
                                                        .clickable { onToggleStarFood(keyword.name) }
                                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                                )
                                            }
                                            Text(
                                                text = keyword.subtitle,
                                                color = TravelTheme.TextSecondary,
                                                fontSize = 11.sp
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = keyword.translation,
                                                color = TravelTheme.AccentLightBlue,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }

                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(
                                                onClick = { onSpeak(keyword.translation) },
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .background(Color.White.copy(alpha = 0.05f), CircleShape)
                                                    .border(1.dp, TravelTheme.OutlineColor, CircleShape)
                                            ) {
                                                Text("📢", fontSize = 15.sp)
                                            }

                                            // Web Search Button (Connected Integration)
                                            IconButton(
                                                onClick = {
                                                    try {
                                                        val searchUrl = "https://www.google.com/search?q=" + java.net.URLEncoder.encode(keyword.translation, "UTF-8")
                                                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(searchUrl)).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
                                                        context.startActivity(intent)
                                                    } catch (e: Exception) {
                                                        onCopy(keyword.translation, keyword.name)
                                                    }
                                                },
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .background(Color.White.copy(alpha = 0.05f), CircleShape)
                                                    .border(1.dp, TravelTheme.OutlineColor, CircleShape)
                                            ) {
                                                Text("🌐", fontSize = 15.sp)
                                            }

                                            IconButton(
                                                onClick = { onCopy(keyword.translation, keyword.name) },
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .background(Color.White.copy(alpha = 0.05f), CircleShape)
                                                    .border(1.dp, TravelTheme.OutlineColor, CircleShape)
                                            ) {
                                                CustomCopyIcon(color = Color.White, modifier = Modifier.size(13.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// Tab 3: Survival Phrase List styled like the "Sleek Interface" warning card design
@Composable
fun SurvivalCardsTabContent(
    customSurvivalCards: List<SurvivalCard>,
    onCardSelect: (SurvivalCard) -> Unit,
    starredCards: Set<String>,
    onToggleStarCard: (String) -> Unit,
    onAddCustomCard: (SurvivalCard) -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("全部") }
    var showAddDialog by remember { mutableStateOf(false) }

    // Dialog Input State for Registration
    var titleInput by remember { mutableStateOf("") }
    var descInput by remember { mutableStateOf("") }
    var transInput by remember { mutableStateOf("") }
    var catInput by remember { mutableStateOf("自訂") }

    val categories = listOf("全部", "緊急", "交通", "餐飲", "購物", "住宿", "地名", "單字", "對話", "自訂")

    val totalCards = SurvivalCards + customSurvivalCards

    val filteredCards = totalCards.filter { card ->
        val matchesSearch = card.title.contains(searchQuery, ignoreCase = true) ||
                card.description.contains(searchQuery, ignoreCase = true) ||
                card.translation.contains(searchQuery, ignoreCase = true)
        val matchesCategory = selectedCategory == "全部" || 
                (selectedCategory == "自訂" && customSurvivalCards.contains(card)) ||
                (card.category == selectedCategory)
        matchesSearch && matchesCategory
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 8.dp)
    ) {
        // Search & Custom Add Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("搜尋生存字卡...", color = TravelTheme.TextSecondary, fontSize = 13.sp) },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = TravelTheme.TextPrimary,
                    focusedContainerColor = TravelTheme.CardBg,
                    unfocusedContainerColor = TravelTheme.CardBg,
                    disabledContainerColor = TravelTheme.CardBg,
                    cursorColor = TravelTheme.AccentBlue,
                    focusedIndicatorColor = TravelTheme.AccentBlue,
                    unfocusedIndicatorColor = TravelTheme.CardBorder
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .border(1.dp, TravelTheme.CardBorder, RoundedCornerShape(12.dp))
            )

            Button(
                onClick = { showAddDialog = true },
                colors = ButtonDefaults.buttonColors(
                    containerColor = TravelTheme.AccentBlue,
                    contentColor = Color(0xFF002F64)
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(48.dp)
            ) {
                Text("+ 自訂字卡", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Horizontal Category chips
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(categories) { category ->
                val isSelected = selectedCategory == category
                Surface(
                    onClick = { selectedCategory = category },
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) TravelTheme.AccentBlue else TravelTheme.CardBg,
                    border = BorderStroke(1.dp, if (isSelected) TravelTheme.AccentBlue else TravelTheme.OutlineColor),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text(
                        text = category,
                        color = if (isSelected) Color(0xFF002F64) else TravelTheme.TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (filteredCards.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("💡", fontSize = 48.sp)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("沒有找到相符的應急或自訂字卡", color = TravelTheme.TextSecondary, fontSize = 14.sp)
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filteredCards) { card ->
                    val isStarred = starredCards.contains(card.title)
                    Card(
                        colors = CardDefaults.cardColors(containerColor = TravelTheme.EmergencyBg),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, if (isStarred) TravelTheme.AccentGold else TravelTheme.OutlineColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onCardSelect(card) }
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = card.title,
                                        color = TravelTheme.EmergencyAccent,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    // Star Toggle
                                    Text(
                                        text = if (isStarred) "★" else "☆",
                                        color = if (isStarred) TravelTheme.AccentGold else TravelTheme.TextSecondary.copy(alpha = 0.5f),
                                        fontSize = 14.sp,
                                        modifier = Modifier
                                            .clickable { onToggleStarCard(card.title) }
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    // Category visual capsule label
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(TravelTheme.Background)
                                            .border(1.dp, TravelTheme.CardBorder, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = card.category,
                                            color = TravelTheme.TextSecondary,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(TravelTheme.Background)
                                            .border(1.dp, TravelTheme.CardBorder, RoundedCornerShape(12.dp))
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "🔎 放大顯示",
                                            color = TravelTheme.AccentLightBlue,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = card.description,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )

                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = card.translation,
                                color = TravelTheme.TextSecondary,
                                fontSize = 13.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    // Custom Word Card Offline Generator Dialog
    if (showAddDialog) {
        Dialog(
            onDismissRequest = { showAddDialog = false }
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = TravelTheme.CardBg),
                border = BorderStroke(1.dp, TravelTheme.OutlineColor),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = "➕ 註冊自訂生存字卡",
                        color = TravelTheme.AccentBlue,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("標題 (中文，如：請開後車廂)", color = TravelTheme.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        TextField(
                            value = titleInput,
                            onValueChange = { titleInput = it },
                            placeholder = { Text("例如：洗手間在哪裡？", fontSize = 13.sp) },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = TravelTheme.TextPrimary,
                                focusedContainerColor = TravelTheme.Background,
                                unfocusedContainerColor = TravelTheme.Background
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("日文翻譯 (將會以此進行一鍵播音或給人看)", color = TravelTheme.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        TextField(
                            value = transInput,
                            onValueChange = { transInput = it },
                            placeholder = { Text("例如：トイレはどこですか？", fontSize = 13.sp) },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = TravelTheme.TextPrimary,
                                focusedContainerColor = TravelTheme.Background,
                                unfocusedContainerColor = TravelTheme.Background
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("說明與附註 (中文)", color = TravelTheme.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        TextField(
                            value = descInput,
                            onValueChange = { descInput = it },
                            placeholder = { Text("例如：於米子車站尋找廁所時緊急向站員出示", fontSize = 13.sp) },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = TravelTheme.TextPrimary,
                                focusedContainerColor = TravelTheme.Background,
                                unfocusedContainerColor = TravelTheme.Background
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("分類歸屬", color = TravelTheme.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            listOf("緊急", "交通", "餐飲", "購物").forEach { cat ->
                                val isSel = catInput == cat
                                Surface(
                                    onClick = { catInput = cat },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSel) TravelTheme.AccentBlue else TravelTheme.Background,
                                    border = BorderStroke(1.dp, if (isSel) TravelTheme.AccentBlue else TravelTheme.OutlineColor),
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Text(
                                        text = cat,
                                        color = if (isSel) Color(0xFF002F64) else TravelTheme.TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Action Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { showAddDialog = false }) {
                            Text("取消", color = TravelTheme.TextSecondary, fontWeight = FontWeight.Bold)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (titleInput.isNotBlank() && transInput.isNotBlank()) {
                                    val customCard = SurvivalCard(
                                        title = titleInput,
                                        translation = transInput,
                                        description = descInput.ifBlank { "使用者離線註冊的生存字卡" },
                                        category = catInput
                                    )
                                    onAddCustomCard(customCard)
                                    // Reset Fields
                                    titleInput = ""
                                    transInput = ""
                                    descInput = ""
                                    showAddDialog = false
                                } else {
                                    Toast.makeText(context, "請輸入標題與日文翻譯內容", Toast.LENGTH_SHORT).show()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = TravelTheme.AccentBlue),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("儲存生存卡", color = Color(0xFF002F64), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

// Tab 4: Survival Tools (Yen Calculator, Travel Checklist, Theme Switcher)
@Composable
fun TravelToolsTabContent(
    currentTheme: ThemePreset,
    onThemeChange: (ThemePreset) -> Unit,
    onCopy: (String, String) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val sharedPrefs = remember { context.getSharedPreferences("exchange_rate_prefs", Context.MODE_PRIVATE) }
    var jpyInput by remember { mutableStateOf("1000") }
    var conversionRate by remember { mutableStateOf(sharedPrefs.getFloat("cached_conversion_rate", 0.215f)) }
    var isUpdatingRate by remember { mutableStateOf(false) }
    var rateSourceText by remember { mutableStateOf(sharedPrefs.getString("cached_rate_source", "預設值 (建議聯網)") ?: "預設值 (建議聯網)") }
    var lastUpdatedTimeStr by remember { mutableStateOf(sharedPrefs.getString("cached_rate_time", "") ?: "") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun fetchLiveRate() {
        coroutineScope.launch {
            isUpdatingRate = true
            errorMessage = null
            try {
                val rate = withContext(Dispatchers.IO) {
                    val url = URL("https://open.er-api.com/v6/latest/JPY")
                    val conn = url.openConnection() as HttpURLConnection
                    conn.requestMethod = "GET"
                    conn.connectTimeout = 8000
                    conn.readTimeout = 8000
                    conn.connect()
                    
                    if (conn.responseCode == 200) {
                        val jsonText = conn.inputStream.bufferedReader().use { it.readText() }
                        val json = JSONObject(jsonText)
                        if (json.has("rates")) {
                            val ratesObj = json.getJSONObject("rates")
                            if (ratesObj.has("TWD")) {
                                ratesObj.getDouble("TWD").toFloat()
                            } else null
                        } else null
                    } else null
                }
                if (rate != null) {
                    conversionRate = rate
                    rateSourceText = "聯網自動更新"
                    
                    val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                    val timeStr = "更新於 " + sdf.format(Date())
                    lastUpdatedTimeStr = timeStr
                    
                    try {
                        sharedPrefs.edit()
                            .putFloat("cached_conversion_rate", rate)
                            .putString("cached_rate_source", "上一次成功更新的值")
                            .putString("cached_rate_time", timeStr)
                            .apply()
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                    
                    Toast.makeText(context, "匯率已自動更新！1 JPY ≈ $rate TWD", Toast.LENGTH_SHORT).show()
                } else {
                    errorMessage = "格式解析錯誤，採用上一次快取"
                }
            } catch (e: Exception) {
                e.printStackTrace()
                errorMessage = "自動更新失敗: ${e.localizedMessage ?: "網路異常"}，已載入上一次快取"
            } finally {
                isUpdatingRate = false
            }
        }
    }

    var selectedWeatherLocation by remember { mutableStateOf("鳥取砂丘") }
    var weatherData by remember { mutableStateOf<WeatherInfo?>(null) }
    var isFetchingWeather by remember { mutableStateOf(false) }
    var weatherError by remember { mutableStateOf<String?>(null) }

    fun fetchWeather(location: String) {
        val (lat, lon) = when (location) {
            "鳥取砂丘" -> Pair(35.5011, 134.2351)
            "城崎溫泉" -> Pair(35.6264, 134.8117)
            "境港海邊" -> Pair(35.5492, 133.2306)
            "倉敷美觀" -> Pair(34.5966, 133.7712)
            "神戶三宮" -> Pair(34.6901, 135.1955)
            else -> Pair(35.5011, 134.2351)
        }
        
        coroutineScope.launch {
            isFetchingWeather = true
            weatherError = null
            try {
                val data = withContext(Dispatchers.IO) {
                    val urlStr = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current_weather=true"
                    val url = java.net.URL(urlStr)
                    val conn = url.openConnection() as java.net.HttpURLConnection
                    conn.requestMethod = "GET"
                    conn.connectTimeout = 6000
                    conn.readTimeout = 6000
                    conn.connect()
                    
                    if (conn.responseCode == 200) {
                        val jsonText = conn.inputStream.bufferedReader().use { it.readText() }
                        val json = org.json.JSONObject(jsonText)
                        if (json.has("current_weather")) {
                            val currJson = json.getJSONObject("current_weather")
                            val temp = currJson.getDouble("temperature").toFloat()
                            val wind = currJson.getDouble("windspeed").toFloat()
                            val code = currJson.getInt("weathercode")
                            val isDayNum = if (currJson.has("is_day")) currJson.getInt("is_day") else 1
                            WeatherInfo(temp, wind, code, isDayNum == 1, location)
                        } else null
                    } else null
                }
                if (data != null) {
                    weatherData = data
                } else {
                    weatherError = "氣象衛星資訊解析失敗"
                }
            } catch (e: Exception) {
                e.printStackTrace()
                weatherError = "連線氣象站失敗: ${e.localizedMessage ?: "請檢查網路"}"
            } finally {
                isFetchingWeather = false
            }
        }
    }

    LaunchedEffect(Unit) {
        fetchLiveRate()
    }

    LaunchedEffect(selectedWeatherLocation) {
        fetchWeather(selectedWeatherLocation)
    }

    // Calculate conversion
    val jpyVal = jpyInput.toFloatOrNull() ?: 0f
    val twdVal = String.format("%.1f", jpyVal * conversionRate)

    // Checklist state
    var checklistItems by remember { mutableStateOf(listOf(
        "🪪 護照、登機證與旅行文件",
        "🎫 JR Pass 山陰山陽鐵路周遊券",
        "📱 實體上網卡 / eSIM QR Code",
        "🧥 大山祭典/高地防風保暖外套",
        "🥾 出雲大社參道/健行止滑鞋",
        "🔋 出門生存行動電源與轉接頭",
        "💴 日幣現金 (山陰許多小店僅收現金)",
        "💊 隨身常備藥品與生存急救包"
    )) }
    var checkedItems by remember { mutableStateOf(setOf<String>()) }
    var customCheckItem by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Welcome and intro
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = TravelTheme.CardBg),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, TravelTheme.CardBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "🧰 山陰行前工具箱",
                        color = TravelTheme.AccentBlue,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "本工具箱支援離線與即時聯網更新。包含最新日幣即時匯率換算、精選行李打包清單及主題風格切換，是您探訪神話山陰的完美生存利器。",
                        color = TravelTheme.TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
            }
        }

        // 1. Currency Offline Calculator Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = TravelTheme.CardBg),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, TravelTheme.CardBorder)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("💴", fontSize = 20.sp)
                            Column {
                                Text("日幣 ⇌ 台幣即時換算", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = if (lastUpdatedTimeStr.isNotEmpty()) "即時匯率：1 JPY ≈ ${String.format("%.4f", conversionRate)} TWD ($lastUpdatedTimeStr)" else "目前匯率基準：1 JPY ≈ ${String.format("%.4f", conversionRate)} TWD ($rateSourceText)",
                                    color = TravelTheme.TextSecondary,
                                    fontSize = 10.sp
                                )
                            }
                        }

                        // Refresh Icon/Button
                        IconButton(
                            onClick = { fetchLiveRate() },
                            enabled = !isUpdatingRate,
                            modifier = Modifier.size(36.dp)
                        ) {
                            if (isUpdatingRate) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = TravelTheme.AccentBlue,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("🔄", fontSize = 16.sp)
                            }
                        }
                    }

                    errorMessage?.let { err ->
                        Text(
                            text = "⚠️ $err",
                            color = Color(0xFFE25C5C),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextField(
                            value = jpyInput,
                            onValueChange = { jpyInput = it },
                            placeholder = { Text("輸入日幣金額...", fontSize = 13.sp) },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = TravelTheme.TextPrimary,
                                focusedContainerColor = TravelTheme.Background,
                                unfocusedContainerColor = TravelTheme.Background,
                                disabledContainerColor = TravelTheme.Background,
                                cursorColor = TravelTheme.AccentBlue,
                                focusedIndicatorColor = TravelTheme.AccentBlue,
                                unfocusedIndicatorColor = TravelTheme.CardBorder
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .border(1.dp, TravelTheme.CardBorder, RoundedCornerShape(12.dp))
                        )

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(TravelTheme.AccentBlue.copy(alpha = 0.12f))
                                .border(1.dp, TravelTheme.AccentBlue, RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("JPY", color = TravelTheme.AccentBlue, fontSize = 14.sp, fontWeight = FontWeight.Black)
                        }
                    }

                    // Large Result Badge
                    Card(
                        colors = CardDefaults.cardColors(containerColor = TravelTheme.Background),
                        border = BorderStroke(1.dp, TravelTheme.OutlineColor),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("換算結果 (新台幣)", color = TravelTheme.TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text("≈ NT$ $twdVal", color = TravelTheme.AccentBlue, fontSize = 20.sp, fontWeight = FontWeight.Black)
                            }

                            Button(
                                onClick = { onCopy("NT$ $twdVal", "匯率計算結果") },
                                colors = ButtonDefaults.buttonColors(containerColor = TravelTheme.CardBg),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, TravelTheme.CardBorder),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    CustomCopyIcon(color = Color.White, modifier = Modifier.size(10.dp))
                                    Text("複製金額", color = Color.White, fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    // Quick increment tags
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(500, 1000, 5000, 10000).forEach { inc ->
                            Surface(
                                onClick = {
                                    val cur = jpyInput.toIntOrNull() ?: 0
                                    jpyInput = (cur + inc).toString()
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = TravelTheme.Background,
                                border = BorderStroke(1.dp, TravelTheme.OutlineColor),
                                modifier = Modifier
                                    .padding(vertical = 2.dp)
                                    .height(34.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp)
                                ) {
                                    Text(
                                        text = "+$inc",
                                        color = TravelTheme.TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // Clear Button
                        Surface(
                            onClick = { jpyInput = "" },
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFE25C5C).copy(alpha = 0.15f),
                            border = BorderStroke(1.dp, Color(0xFFE25C5C)),
                            modifier = Modifier
                                .padding(vertical = 2.dp)
                                .height(34.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            ) {
                                Text(
                                    text = "清除",
                                    color = Color(0xFFE25C5C),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Live Weather Station Card (Online Connection)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = TravelTheme.CardBg),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, TravelTheme.CardBorder)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("☀️", fontSize = 20.sp)
                            Column {
                                Text("山陰景點 ⇌ 即時氣象觀測台", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text("串接即時氣象衛星數據系統 (WiFi/LTE)", color = TravelTheme.TextSecondary, fontSize = 10.sp)
                            }
                        }

                        // Refresh Weather Icon
                        IconButton(
                            onClick = { fetchWeather(selectedWeatherLocation) },
                            enabled = !isFetchingWeather,
                            modifier = Modifier.size(36.dp)
                        ) {
                            if (isFetchingWeather) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = TravelTheme.AccentLightBlue,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("🔄", fontSize = 15.sp)
                            }
                        }
                    }

                    // Horizontal selections
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf("鳥取砂丘", "城崎溫泉", "境港海邊", "倉敷美觀", "神戶三宮").forEach { loc ->
                            val isSel = selectedWeatherLocation == loc
                            Surface(
                                onClick = { selectedWeatherLocation = loc },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSel) TravelTheme.AccentLightBlue.copy(alpha = 0.25f) else TravelTheme.Background,
                                border = BorderStroke(1.dp, if (isSel) TravelTheme.AccentLightBlue else TravelTheme.OutlineColor),
                                modifier = Modifier
                                    .padding(vertical = 2.dp)
                                    .height(34.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp)
                                ) {
                                    Text(
                                        text = loc,
                                        color = if (isSel) TravelTheme.AccentLightBlue else TravelTheme.TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    // Display details
                    if (isFetchingWeather && weatherData == null) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = TravelTheme.Background),
                            border = BorderStroke(1.dp, TravelTheme.CardBorder),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(92.dp)
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = TravelTheme.AccentLightBlue, strokeWidth = 2.dp)
                                    Text("正在連線日本氣象衛星數據...", color = TravelTheme.TextSecondary, fontSize = 12.sp)
                                }
                            }
                        }
                    } else if (weatherError != null) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = TravelTheme.Background),
                            border = BorderStroke(1.dp, Color(0xFFE25C5C).copy(alpha = 0.4f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("⚠️ $weatherError", color = Color(0xFFE25C5C), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Button(
                                    onClick = { fetchWeather(selectedWeatherLocation) },
                                    colors = ButtonDefaults.buttonColors(containerColor = TravelTheme.CardBg),
                                    border = BorderStroke(1.dp, TravelTheme.OutlineColor),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Text("按此重試聯網", color = Color.White, fontSize = 11.sp)
                                }
                            }
                        }
                    } else {
                        weatherData?.let { w ->
                            val descText = when (w.weathercode) {
                                0 -> "晴空萬里 ☀️"
                                1, 2, 3 -> "晴時多雲 ⛅"
                                45, 48 -> "霧氣繚繞 🌫️"
                                51, 53, 55 -> "綿綿細雨 🌧️"
                                61, 63, 65 -> "局部陣雨 🌧️"
                                71, 73, 75 -> "初雪紛飛 ❄️"
                                80, 81, 82 -> "狂風暴雨 ⛈️"
                                else -> "溫和多雲 ☁️"
                            }

                            val tipText = when {
                                w.temp < 15f -> "氣溫偏低約 ${w.temp}°C，提醒您穿備防寒大衣外套！🧥"
                                w.weathercode >= 51 -> "日本當地目前有雨，外出漫步請攜帶雨具！☔"
                                w.weathercode <= 3 -> "當地晴天好景象，適合外湯拍照或砂丘登頂拍攝！📸"
                                else -> "天候尚屬宜人，適合放鬆遊歷山陰！🎒"
                            }

                            Card(
                                colors = CardDefaults.cardColors(containerColor = TravelTheme.Background),
                                border = BorderStroke(1.dp, TravelTheme.OutlineColor),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(w.locationName + " 即時天候", color = TravelTheme.TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            Text(descText, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                        }

                                        Column(horizontalAlignment = Alignment.End) {
                                            Text("觀測溫度", color = TravelTheme.TextSecondary, fontSize = 9.sp)
                                            Text("${w.temp} °C", color = TravelTheme.AccentLightBlue, fontSize = 22.sp, fontWeight = FontWeight.Black)
                                        }
                                    }

                                    HorizontalDivider(color = TravelTheme.CardBorder.copy(alpha = 0.5f), thickness = 0.5.dp)

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("🛰️ 衛星風速：${w.windspeed} km/h", color = TravelTheme.TextSecondary, fontSize = 10.sp)
                                        Text("日照狀態：${if (w.isDay) "白天明亮 ☀️" else "夜間靜謐 🌙"}", color = TravelTheme.TextSecondary, fontSize = 10.sp)
                                    }

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(TravelTheme.AccentLightBlue.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "💡 貼心準備指引：$tipText",
                                            color = TravelTheme.AccentLightBlue,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Luggage Checklist Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = TravelTheme.CardBg),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, TravelTheme.CardBorder)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("🎒", fontSize = 20.sp)
                            Column {
                                Text("行李打包 & 生存清點清單", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text("已清點 ${checkedItems.size} / ${checklistItems.size} 件物品", color = TravelTheme.TextSecondary, fontSize = 10.sp)
                            }
                        }

                        // Reset Checklist progress
                        Text(
                            text = "重置",
                            color = TravelTheme.AccentBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clickable { checkedItems = emptySet() }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    // Progress bar
                    val progress = if (checklistItems.isNotEmpty()) {
                        (checkedItems.size.toFloat() / checklistItems.size).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(TravelTheme.Background)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progress)
                                .clip(RoundedCornerShape(3.dp))
                                .background(TravelTheme.AccentBlue)
                        )
                    }

                    // Checklist Column loop
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        checklistItems.forEach { item ->
                            val isChecked = checkedItems.contains(item)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isChecked) TravelTheme.Background.copy(alpha = 0.5f) else Color.Transparent)
                                    .clickable {
                                        checkedItems = if (isChecked) checkedItems - item else checkedItems + item
                                    }
                                    .padding(vertical = 8.dp, horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (isChecked) TravelTheme.AccentBlue else TravelTheme.Background)
                                        .border(1.dp, if (isChecked) TravelTheme.AccentBlue else TravelTheme.CardBorder, RoundedCornerShape(4.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isChecked) {
                                        Text("✓", color = Color(0xFF002F64), fontSize = 12.sp, fontWeight = FontWeight.Black)
                                    }
                                }

                                Text(
                                    text = item,
                                    color = if (isChecked) TravelTheme.TextSecondary else Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = if (isChecked) FontWeight.Normal else FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Add Custom Checklist Item
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextField(
                            value = customCheckItem,
                            onValueChange = { customCheckItem = it },
                            placeholder = { Text("新增自訂物品...", fontSize = 12.sp) },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = TravelTheme.TextPrimary,
                                focusedContainerColor = TravelTheme.Background,
                                unfocusedContainerColor = TravelTheme.Background
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                        )

                        Button(
                            onClick = {
                                if (customCheckItem.isNotBlank()) {
                                    checklistItems = checklistItems + customCheckItem.trim()
                                    customCheckItem = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = TravelTheme.Background),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, TravelTheme.OutlineColor),
                            modifier = Modifier.height(44.dp)
                        ) {
                            Text("新增", color = TravelTheme.AccentBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // 3. Theme Preset Selector
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = TravelTheme.CardBg),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, TravelTheme.CardBorder)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("🎨", fontSize = 20.sp)
                        Column {
                            Text("視覺風格主題切換", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("精選 5 款山陰生存暗黑對比配色", color = TravelTheme.TextSecondary, fontSize = 10.sp)
                        }
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ThemePreset.entries.forEach { theme ->
                            val isSelected = currentTheme == theme
                            Surface(
                                onClick = {
                                    onThemeChange(theme)
                                    Toast.makeText(context, "已套用風格：${theme.displayName.substringAfter("(").substringBefore(")")}", Toast.LENGTH_SHORT).show()
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) TravelTheme.Background else TravelTheme.Background.copy(alpha = 0.4f),
                                border = BorderStroke(1.dp, if (isSelected) TravelTheme.AccentBlue else TravelTheme.CardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        // Visual primary colors palette preview indicator bubbles
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(theme.background))
                                            Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(theme.accentBlue))
                                            Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(theme.emergencyAccent))
                                        }

                                        Text(
                                            text = theme.displayName,
                                            color = if (isSelected) Color.White else TravelTheme.TextSecondary,
                                            fontSize = 13.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(if (isSelected) TravelTheme.AccentBlue else Color.Transparent)
                                            .border(1.dp, if (isSelected) TravelTheme.AccentBlue else TravelTheme.CardBorder, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isSelected) {
                                            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF002F64)))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// Customized Canvas Copier Icon
@Composable
fun CustomCopyIcon(
    color: Color,
    modifier: Modifier = Modifier
) {
    androidx.compose.foundation.Canvas(modifier = modifier.size(16.dp)) {
        val strokeWidth = 1.5.dp.toPx()
        // Backward background copy paper sheet
        drawRoundRect(
            color = color.copy(alpha = 0.45f),
            topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
            size = Size(9.dp.toPx(), 9.dp.toPx()),
            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
            style = Stroke(width = strokeWidth)
        )
        // Frontend foreground main paper sheet
        drawRoundRect(
            color = color,
            topLeft = Offset(5.dp.toPx(), 5.dp.toPx()),
            size = Size(9.dp.toPx(), 9.dp.toPx()),
            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
            style = Stroke(width = strokeWidth)
        )
    }
}

// ================= APP DATABASES =================

val DaysList = listOf(
    DayItinerary(
        dayNumber = 1,
        date = "6/1 (一)",
        title = "神戶 ➔ 城崎溫泉",
        stayName = "城崎溫泉 (特級溫泉旅館)",
        stayJp = "城崎温泉",
        timeline = listOf(
            TimelineItem("下午", "抵達神戶機場", "神戸空港", "神戸空港", address = "兵庫県神戸市中央区神戸空港1", phone = "078-304-7777", website = "https://www.kobe-airport.co.jp"),
            TimelineItem("下午", "三宮站兌換 JR Pass 周遊券", "三ノ宮駅 (JR Pass 三陰岡山鐵路券)", "三ノ宮駅"),
            TimelineItem("傍晚", "搭特急往城崎溫泉", "特急 こうのとり / 特急 はまかぜ", "城崎温泉 行き 特急"),
            TimelineItem("晚上", "旅館精緻晚餐與外湯巡禮樂", "外湯めぐり (七大外湯巡禮)", "外湯めぐり")
        )
    ),
    DayItinerary(
        dayNumber = 2,
        date = "6/2 (二)",
        title = "城崎海洋世界與日落之湯",
        stayName = "城崎溫泉 (外湯漫遊)",
        stayJp = "城崎温泉",
        timeline = listOf(
            TimelineItem("09:30", "搭巴士至「城崎海洋世界」體驗釣竹莢魚樂趣", "城崎マリンワールド", "城崎マリンワールド", address = "兵庫県豊岡市瀬戸1090", phone = "0796-28-2300", website = "https://marineworld.seazoo.co.jp"),
            TimelineItem("午餐", "品嚐海中苑豪華海鮮丼", "おけしょう鮮魚の海中苑", "おけしょう鮮魚の海中苑", address = "兵庫県豊岡市城崎町湯島132", phone = "0796-29-4832", website = "http://www.okesyo.co.jp/kaichuen"),
            TimelineItem("下午", "乘城崎纜車俯看溫泉街景", "城崎温泉ロープウェイ", "城崎温泉ロープウェイ", address = "兵庫県豊岡市城崎町湯島806-1", phone = "0796-32-3300", website = "http://www.kinosaki-ropeway.co.jp"),
            TimelineItem("傍晚", "漫遊至名湯：御所之湯放鬆", "御所の湯", "御所の湯", address = "兵庫県豊岡市城崎町湯島448", phone = "0796-32-2314", website = "https://kinosaki-spa.gr.jp/about/goshonoyu")
        )
    ),
    DayItinerary(
        dayNumber = 3,
        date = "6/3 (三)",
        title = "溫泉街慢活與出石皿蕎麥麵",
        stayName = "城崎溫泉",
        stayJp = "城崎温泉",
        timeline = listOf(
            TimelineItem("早上", "城崎溫泉古雅街道放空悠閒漫遊", "城崎温泉街散策", "城崎温泉街"),
            TimelineItem("下午", "搭乘巴士前往古樸出石小鎮", "出石城下町", "出石城下町", address = "兵庫県豊岡市出石町內町104-7", phone = "0796-52-4806", website = "https://www.izushi.co.jp"),
            TimelineItem("中午", "品嚐特產「出石皿蕎麥麵（近又）」", "出石そば 近又", "出石そば 近又", address = "兵庫県豊岡市出石町八木150", phone = "0796-52-2268", website = "https://www.kinmata.jp"),
            TimelineItem("傍晚", "踏上歸途搭巴士返回城崎溫泉", "城崎温泉", "城崎温泉")
        )
    ),
    DayItinerary(
        dayNumber = 4,
        date = "6/4 (四)",
        title = "奔向鳥取 ➔ 三萬日圓包車神社砂丘",
        stayName = "鳥取 Super Hotel",
        stayJp = "スーパーホテル鳥取駅前",
        timeline = listOf(
            TimelineItem("09:30", "城崎溫泉站出發", "城崎温泉駅", "城崎温泉駅"),
            TimelineItem("10:16", "抵達濱坂站，辦理轉車", "浜坂駅", "浜坂駅"),
            TimelineItem("11:13", "順利抵達鳥取站", "鳥取駅", "鳥取駅"),
            TimelineItem("午餐", "品嚐風味濃郁的 Gottsuo 牛骨拉麵", "ごっつおラーメン 鳥取駅前店", "ごっつおラーメン 鳥取駅前店", address = "鳥取県鳥取市栄町705", phone = "0857-29-3738", website = "http://www.gottsuorametottori.com"),
            TimelineItem("下午", "放行李至鳥取 Super Hotel 旅館", "スーパーホテル鳥取駅前", "スーパーホテル鳥取駅前", address = "鳥取県鳥取市栄町755", phone = "0857-37-9000", website = "https://www.superhotel.co.jp"),
            TimelineItem("14:00", "搭乘 ¥6,000 外國人特惠包車計程車（白兔神社路線）", "外国人専用1000円タクシー (白兎神社)", "白兎神社", address = "鳥取県鳥取市白兎603", phone = "0857-59-0047", website = "https://hakutojinja.jp"),
            TimelineItem("17:30", "順利抵達壯闊的鳥取砂丘 (包車在此結束)", "鳥取砂丘", "鳥取砂丘", address = "鳥取県鳥取市福部町湯山2164-661", phone = "0857-22-3318", website = "https://www.tottori-guide.jp/sakyu"),
            TimelineItem("傍晚", "鳥取砂丘拍攝火紅落日，隨後乘公車回鳥取市區", "鳥取砂丘 (夕日撮影)", "鳥取砂丘")
        )
    ),
    DayItinerary(
        dayNumber = 5,
        date = "6/5 (五)",
        title = "移動至境港 ➔ 雲霄飛車橋與妖怪街",
        stayName = "境港 御宿野乃",
        stayJp = "天然温泉 境港 夕凪の湯 御宿 野乃",
        timeline = listOf(
            TimelineItem("早上", "由鳥取乘JR前去境港", "境港駅", "境港駅"),
            TimelineItem("中午", "寄放行李於高口碑 境港 御宿野乃", "天然温泉 境港 夕凪の湯 御宿 野乃", "天然温泉 境港 夕凪の湯 御宿 野乃", address = "鳥取県境港市大正町216", phone = "0859-44-5489", website = "https://www.hotespa.net/hotels/noyono_sakaiminato"),
            TimelineItem("下午", "前往極具震撼力的江島大橋（雲霄飛車橋）拍攝", "江島大橋", "江島大橋", address = "鳥取県境港市江島 / 島根県松江市八束町"),
            TimelineItem("15:00", "漫遊水木茂妖怪一條街，尋找各式可愛妖怪雕像與紀念蓋章", "水木しげるロード", "水木しげるロード", address = "鳥取県境港市大正町", website = "https://www.mizuki-road.jp"),
            TimelineItem("晚上", "享用境港當季新鮮肥美的紅楚蟹料理與刺身", "紅ずわい蟹料理", "紅ずわい蟹")
        )
    ),
    DayItinerary(
        dayNumber = 6,
        date = "6/6 (六)",
        title = "松江城川遊船 ➔ 宍道湖經典夕陽鑑賞",
        stayName = "松江新大谷飯店",
        stayJp = "ホテル一畑 / 松江ニューオータニ",
        timeline = listOf(
            TimelineItem("早上", "離開境港，搭乘JR或巴士前往島根松江市區", "松江駅", "松江駅"),
            TimelineItem("中午", "品嚐松江藩主御用家傳鯛魚茶泡飯", "皆美館 (家伝鯛めし)", "皆美館", address = "島根県松江市末次本町14", phone = "0852-21-5131", website = "https://www.minami-g.co.jp/minamikan"),
            TimelineItem("下午", "漫步松江城天守，乘古典堀川遊覽船護城河巡禮", "松江城 / 堀川遊覧船", "松江城 & 堀川遊覧船", address = "島根県松江市殿町1-5", phone = "0852-21-4030", website = "https://www.matsue-castle.jp"),
            TimelineItem("傍晚", "松江宍道湖畔觀賞名列日本夕陽百選的絕美火紅日落", "宍道湖の夕日", "宍道湖 夕日", address = "島根県松江市袖師町5番地 (夕日テラス)"),
            TimelineItem("晚上", "享用當地著名的宍道湖七珍之蜆貝味噌湯與香燒鰻魚", "宍道湖七珍料理 川京", "川京", address = "島根県松江市末次本町65", phone = "0852-21-1186")
        )
    ),
    DayItinerary(
        dayNumber = 7,
        date = "6/7 (日)",
        title = "出雲大社結緣 ➔ 日御碕極致海景之旅",
        stayName = "松江新大谷飯店",
        stayJp = "ホテル一畑 / 松江ニューオータニ",
        timeline = listOf(
            TimelineItem("早上", "搭乘一畑電車（神話大社號）前往出雲大社", "一畑電車 (大社線)", "一畑電車"),
            TimelineItem("上午", "參拜全日本神話結緣中心出雲大社與巨大注連繩", "出雲大社 参拝", "出雲大社", address = "島根県出雲市大社町杵築東195", phone = "0853-53-3100", website = "https://izumooyashiro.or.jp"),
            TimelineItem("午餐", "品嚐創業250年歷史的古雅出雲割子蕎麥麵", "出雲そば 荒木屋", "荒木屋", address = "島根県出雲市大社町杵築東273", phone = "0853-53-2352"),
            TimelineItem("下午", "前往日本最高石造日御碕燈塔迎接蔚藍海浪震撼", "出雲日御碕灯台", "出雲日御碕灯台", address = "島根県出雲市大社町日御碕1478", phone = "0853-54-5341"),
            TimelineItem("傍晚", "回神門通品嚐溫熱軟綿的出雲善哉紅豆年糕湯", "出雲ぜんざい", "出雲ぜんざい", address = "島根県出雲市大社町杵築南840-1"),
            TimelineItem("晚上", "回松江市區，在老字號居酒屋品嚐島根和牛配山陰地酒", "島根和牛 炭火焼", "しまね和牛")
        )
    ),
    DayItinerary(
        dayNumber = 8,
        date = "6/8 (一)",
        title = "日本第一美足立美術館 ➔ 皆生溫泉極上泡湯",
        stayName = "皆生溫泉 华水亭",
        stayJp = "皆生温泉 華水亭 / 湯喜望 白砂",
        timeline = listOf(
            TimelineItem("09:15", "自松江搭乘國鐵火車前往安來站，搭乘接駁車拜訪美術館", "足立美術館", "足立美術館"),
            TimelineItem("上午", "欣賞連續年年蟬聯日本第一最美庭園的自然畫卷與山水畫", "足立美術館 庭園鑑賞", "足立美術館", address = "島根県安来市古川町320", phone = "0854-28-7111", website = "https://www.adachi-museum.or.jp"),
            TimelineItem("下午", "移動至米子皆生溫泉，入住臨海高口碑溫泉旅館", "皆生温泉 華水亭", "皆生温泉 華水亭", address = "鳥取県米子市皆生温泉4-19-10", phone = "0859-33-0001", website = "https://www.kasuitei.jp"),
            TimelineItem("傍晚", "皆生溫泉海濱沙灘散步、享受潮風足湯，遠眺大山山色", "皆生温泉 海岸散策", "皆生温泉"),
            TimelineItem("晚上", "旅館內享用松葉蟹與A5黑毛和牛雙主角精緻懷石大餐", "溫泉懷石晚餐 (松葉蟹/和牛)", "温泉会席料理")
        )
    ),
    DayItinerary(
        dayNumber = 9,
        date = "6/9 (二)",
        title = "特急跨山 ➔ 倉敷白壁漫遊 ➔ 神戶牛凱旋",
        stayName = "神戶三宮大酒店",
        stayJp = "神戸三宮ユニオンホテル / ダイワロイネット",
        timeline = listOf(
            TimelineItem("08:45", "由米子站搭乘王牌特急「八雲號(Yakumo)」跨越山陰山陽", "特急 やくも (岡山行)", "特急 やくも"),
            TimelineItem("11:30", "轉乘抵達古樸、清麗的倉敷美觀地區", "倉敷美観地区", "倉敷美観地区", address = "岡山県倉敷市中央", website = "https://www.kurashiki-tabi.jp"),
            TimelineItem("中午", "品嚐特產備前鯖魚散壽司，隨後在町家品嚐季節水果芭菲", "吾妻寿司 & 三宅商店", "吾妻寿司 / 三宅商店", address = "岡山県倉敷市本町3-11", phone = "086-426-4622"),
            TimelineItem("下午", "漫步倉敷白壁小渠，乘坐手櫓舟劃過垂柳，隨後車行前往神戶", "倉敷川舟流し (手櫓舟體驗)", "倉敷川舟流し"),
            TimelineItem("下午", "前往新長田親眼目睹 1:1 巨型鐵人28號紀念模型", "新長田 鉄人28号モニュメント", "新長田 鉄人28号", address = "兵庫県神戸市長田区若松町6丁目3別館", website = "https://www.kobe-tetsujin.com"),
            TimelineItem("傍晚", "漫步神戶港看地標紅塔與奢華海邊夜景", "神戸ポートタワー (神戸港夜景)", "神戸ポートタワー", address = "兵庫県神戸市中央区波止場町5-5", phone = "078-391-6751", website = "https://www.kobe-port-tower.com"),
            TimelineItem("晚上", "享用超人氣 A5 頂級神戶牛排或炭火燒肉，慶祝旅途圓滿", "神戶牛燒肉 石田屋", "炭火焼肉 石田屋", address = "兵庫県神戸市中央区北長狭通1-2-4", phone = "078-335-2919", website = "https://kobe-ishidaya.com"),
            TimelineItem("深夜", "24小時大型免稅驚安殿堂：唐吉訶德採購伴手禮、藥妝與零食", "MEGAドン・キホーテ 神戸三宮店", "MEGAドン・キホーテ 神戸三宮店", address = "兵庫県神戸市中央区下山手通2-11-5", phone = "078-335-1811", website = "https://www.donki.com")
        )
    ),
    DayItinerary(
        dayNumber = 10,
        date = "6/10 (三)",
        title = "Port Liner ➔ 神戶機場星宇航空完美歸國",
        stayName = "溫慢的家 (台灣)",
        stayJp = "台北 桃園国際空港",
        timeline = listOf(
            TimelineItem("09:00", "三宮搭乘 Port Liner 捷運捷專線", "ポートライナー", "ポートライナー"),
            TimelineItem("11:00", "抵達神戶機場，星宇航空辦理登機 check-in", "神戸空港 (スターラックス航空)", "神戸空港", address = "兵庫県神戸市中央区神戸空港1", phone = "078-304-7777", website = "https://www.kobe-airport.co.jp"),
            TimelineItem("午後", "乘星宇航空客機返回台北桃園，旅程完美結束！", "スターラックス航空", "スターラックス航空")
        )
    )
)

val FoodKeywords = listOf(
    // 城崎/但馬
    FoodKeyword("城崎/但馬", "但馬牛可樂餅 (烤包坊)", "但馬牛コロッケ / 焼き包子", "高評價人氣街頭小吃，外酥內嫩"),
    FoodKeyword("城崎/但馬", "海中苑豪華海鮮丼", "おけしょう鮮魚の海中苑 (海鮮丼)", "溫泉街名氣最高的海產直營店，鮮度與奢華度爆炸"),
    FoodKeyword("城崎/但馬", "正宗出石皿蕎麥麵", "出石皿そば", "出石城下町名物，精緻朱漆小皿分裝，口感彈牙"),
    FoodKeyword("城崎/但馬", "但馬牛肉串烤", "但馬牛串焼き", "現場高溫直火烤製，肉汁飽滿豐腴"),
    FoodKeyword("城崎/但馬", "城崎地元手工精釀生啤", "城崎地ビール (ピルスナー/スタウト)", "溫泉名水與頂級大麥釀製，七大外湯巡禮後必乾一杯"),
    FoodKeyword("城崎/但馬", "城崎極上溫泉布丁", "城崎プリン (たまごプリン)", "使用當地特產新鮮雞蛋與純正生乳特製的極致滑順甜點"),
    FoodKeyword("城崎/但馬", "炭火燒但馬牛牛排", "但馬牛ステーキ (炭火焼き)", "頂級但馬黑毛和牛，油脂分佈極度均勻，入口即化"),
    FoodKeyword("城崎/但馬", "但馬牛燒肉 いろり", "但馬牛炭火焼 いろり (Irori)", "溫泉街正中央人氣老屋，備長炭慢烤頂級但馬牛小排與牛舌"),
    FoodKeyword("城崎/但馬", "圓山菓寮湯熟布丁", "円山菓寮 (城崎プリン)", "焦糖香氣迷人、質地滑嫩如絲的溫泉限定夢幻布丁"),
    FoodKeyword("城崎/但馬", "三國但馬牛排專門店", "但馬牛ステーキ茶屋 三国", "提供A5高等級但馬黑毛和牛，極致濃郁的多汁炭烤厚切排"),
    FoodKeyword("城崎/但馬", "大島松葉蟹全席料理", "大島かに処 (松葉蟹)", "冬春限定頂級松葉蟹生食刺身、炭烤蟹腳與超多汁蟹肉火鍋"),
    FoodKeyword("城崎/但馬", "城崎大黑茶屋", "城崎大黒茶屋 (甘酒/おだんご)", "泡湯後的完美中繼站，手工炙燒糯米糰子配上溫熱甘酒"),

    // 鳥取/砂丘
    FoodKeyword("鳥取/砂丘", "ごっつお鳥取牛骨拉麵", "ごっつおラーメン (牛骨)", "鳥取代表性地道拉麵，使用純牛骨慢火熬製，香濃甘甜"),
    FoodKeyword("鳥取/砂丘", "賀露港夢幻猛者蝦", "モサエビ (生刺身/塩焼き)", "山陰限定！鮮度流失快而無法外運，甜度超越甜蝦"),
    FoodKeyword("鳥取/砂丘", "鳥取和牛炭火燒肉", "鳥取和牛焼肉 (ロース/カルビ)", "奧大山甘甜名水孕育的頂級和牛，香氣濃郁"),
    FoodKeyword("鳥取/砂丘", "二十世紀梨特濃霜淇淋", "二十世紀梨ソフトクリーム", "鳥取最知名特產，果香芬芳、酸甜清爽不膩口"),
    FoodKeyword("鳥取/砂丘", "鳥取香濃砂丘咖哩飯", "鳥取カレー", "日本咖哩消耗量第一大縣，味道醇滑且香氣極具深度"),
    FoodKeyword("鳥取/砂丘", "古法豆腐竹輪", "とうふちくわ (蒸し)", "鳥取傳統江戶古法，豆腐與鮮魚漿 perfect 比例揉合"),
    FoodKeyword("鳥取/砂丘", "因幡白兔黃金饅頭", "因幡の白うさぎ (和菓子)", "鳥取神話白兔造型，外層酥軟內裹細緻蛋黃餡的知名伴手禮"),
    FoodKeyword("鳥取/砂丘", "米其林二星 かに吉", "かに吉 (松葉かに極上コース)", "日本傳奇級松葉蟹天花板名店，主廚神技炭烤、水煮與蟹膏泥"),
    FoodKeyword("鳥取/砂丘", "砂丘旁排隊鯛喜海鮮丼", "鯛喜 (たいき 海鮮丼)", "砂丘展望台旁超人氣名店，滿滿當天捕撈的新鮮漁獲爆視覺"),
    FoodKeyword("鳥取/砂丘", "砂丘會館飛魚漢堡", "砂丘会館 (あごカツバーガー)", "將山陰名物飛魚肉泥炸得金黃酥脆，夾入香濃塔塔醬的創意特產"),
    FoodKeyword("鳥取/砂丘", "たくみ工藝店民藝咖哩", "たくみ割烹店 (鳥取カレー)", "由鳥取民藝之父創立，使用當地和牛與絕美手工民藝磁磚盤盛裝"),
    FoodKeyword("鳥取/砂丘", "大江之鄉自然牧場鬆餅", "大江の郷自然牧場 ココガーデン", "隱藏在鳥取山林，使用頂級天美卵特製的極致空氣感舒芙蕾鬆餅"),

    // 境港/米子
    FoodKeyword("境港/米子", "境港極鮮紅楚蟹料理", "紅ずわい蟹 (姿蒸し/カニ汁)", "境港捕撈量日本第一，蟹肉飽滿多汁，鮮甜程度驚人"),
    FoodKeyword("境港/米子", "大山地道傳承山菜糯米飯", "大山おこわ (郷土料理)", "大山開山迎神祭典傳統油飯，加入豐富香菇與森林野菜"),
    FoodKeyword("境港/米子", "大山白玫瑰牛乳霜淇淋", "白バラ牛乳ソフトクリーム", "日本全境知名的高口碑白玫瑰鮮乳製成，乳香味極致濃郁"),
    FoodKeyword("境港/米子", "かいがん浮誇海鮮丼", "お食事処 かいがん (特上海鮮丼)", "境港漁港旁，海軍風超大分量、CP值令人驚嘆"),
    FoodKeyword("境港/米子", "大山蕎麥麵", "大山そば (鴨南蛮)", "使用名峰大山純淨高山水源與石磨蕎麥粉，香氣樸實沉穩"),
    FoodKeyword("境港/米子", "魚一極上散壽司", "魚一 (Totoichi 境港直送)", "在地漁夫強烈推薦，每天清晨精選剛上岸的生魚片與海膽蓋飯"),
    FoodKeyword("境港/米子", "峰特選日本海活魚居酒屋", "日本海 峰 (米子駅前店)", "米子站前首選居酒屋，現場水槽撈取松葉蟹，活魚刺身肥美"),
    FoodKeyword("境港/米子", "大山寺 寿庵", "大山そば 寿庵", "大山參道旁的十割蕎麥名店，手工研磨充滿草本清香"),
    FoodKeyword("境港/米子", "皆生温泉 仏沙羅館", "皆生温泉 仏沙羅館 (日本海創作)", "皆生溫泉街上知名的高檔懷石老字號，欣賞美景邊品嘗時令海產"),
    FoodKeyword("境港/米子", "本家 すし弁慶", "すし弁慶 (地物回転寿司)", "山陰地區最受歡迎的在地平價迴轉壽司，食材鮮美超越一般連鎖店"),

    // 松江/出雲
    FoodKeyword("松江/出雲", "出雲割子三段蕎麥麵", "出雲割子そば (三段)", "日本三大蕎麥麵之一，將特製醬汁直接淋入圓形漆器盤享用"),
    FoodKeyword("松江/出雲", "宍道湖野生大蜆貝味噌湯", "宍道湖しじみ汁 (味噌汁)", "松江特產宍道湖七珍之一，蜆貝碩大飽滿，滋補解疲勞"),
    FoodKeyword("松江/出雲", "出雲發源紅豆麻糬湯", "出雲ぜんざい (お餅入り)", "紅豆年糕湯發源地，軟糯烤年糕與細緻紅豆湯的完美療癒結合"),
    FoodKeyword("松江/出雲", "松江傳統和菓子茶點", "松江和菓子 & 抹茶", "松江為茶道之都，各式造型優雅精湛的手工和菓子點心"),
    FoodKeyword("松江/出雲", "出雲蕎麥 荒木屋", "出雲そば 荒木屋 (創業250年)", "出雲大社參道旁歷史最悠久老店，充滿古拙木桶香氣的蕎麥麵"),
    FoodKeyword("松江/出雲", "武家屋敷 八雲庵", "八雲庵 (鴨南蛮そば/黒ごま)", "在古代武士住宅庭園中享用甘美鴨肉與濃郁芝麻 and 和風蕎麥麵"),
    FoodKeyword("松江/出雲", "皆美館 皇家鯛魚茶泡飯", "皆美館 (家伝鯛めし)", "松江藩高檔大名御用家傳茶泡飯，細碎鯛魚肉、蛋黃配高湯的絕品"),
    FoodKeyword("松江/出雲", "宍道湖地道川京居酒屋", "川京 (宍道湖七珍料理)", "松江市區必吃古早味，大推烤天然鰻、蜆貝大餐與清酒 pairing"),
    FoodKeyword("松江/出雲", "出雲日本海大惣菜", "大惣 (おおそう 郷土料理)", "經營百年的當地人廚房，各種出雲地方媽媽的道地家常燉菜與天婦羅"),

    // 岡山/神戶
    FoodKeyword("岡山/神戶", "石田屋極上神戶牛燒肉", "炭火焼肉 石田屋。 三宮 (神戸牛)", "神戶最負盛名的牧場直送神戶牛，雪花分布宛如藝術品"),
    FoodKeyword("岡山/神戶", "岡山傳統散壽司", "岡山ばら寿司", "江戶時代流傳至今的備前名產，黑醋飯配上豐盛海鮮野菜"),
    FoodKeyword("岡山/神戶", "清水白桃皇家100%果汁", "清水白桃ジュース", "使用頂級「清水白桃」手壓榨取出，桃香濃郁、奢華無比"),
    FoodKeyword("岡山/神戶", "小豆島極高湯醬油拉麵", "小豆島ラーメン HISHIO", "在倉敷美觀地區河道旁，濃郁炙燒叉燒與黑島醬油湯頭"),
    FoodKeyword("岡山/神戶", "高田屋炭火串燒", "高田屋 倉敷店 (焼き鳥)", "倉敷必朝聖老店，備長炭煙薰出的厚實香氣與酥脆土雞肉串"),
    FoodKeyword("岡山/神戶", "肉匠前田特選和牛燒肉", "焼肉 肉匠前田", "人氣和牛套餐專門店，極致性價比的黑毛和牛大盤炙烤肉"),
    FoodKeyword("岡山/神戶", "吉備糰子伴手禮", "きびだんご (五味太郎ラベル)", "桃太郎神話代表點心，口感軟Q微甜，大受外國遊客歡迎"),
    FoodKeyword("岡山/神戶", "吾妻壽司 備前名物", "吾妻寿司 (岡山駅店)", "創業於明治45年，專售鮮甜馬鮫魚、大青螺與頂級備前鯖魚壽司"),
    FoodKeyword("岡山/神戶", "倉敷 三宅商店", "三宅商店 (町家季節パフェ)", "由江戶時期古町家改建，著名的季節限定高級水果芭菲與蔬菜咖哩"),
    FoodKeyword("岡山/神戶", "有馬溫泉 吉高屋", "吉高屋 (炭酸おせんべい)", "極致酥脆的溫泉水源烘乾碳酸煎餅，以及特製神戶牛佃煮罐頭"),
    FoodKeyword("岡山/神戶", "大正老字號 廣珍軒", "廣珍軒 (岡山最古中華)", "創立於大正14年，傳承古典的中式炸醬拉麵與超大噴汁肉包"),
    FoodKeyword("岡山/神戶", "有馬之里 土山人", "起すだち蕎麦 (土山人)", "有馬溫泉必排隊名店，鋪滿一整圈新鮮切片山橘的超消暑冷蕎麥麵"),
    
    // === 新增在地手作/非連鎖 麵包店與鮮魚餐廳關鍵字 ===
    FoodKeyword("城崎/但馬", "美物 Bloom 木屋可頌", "ベーカリーカフェ ブルーム", "豐岡城崎本地人最愛的森林木屋手感麵包，可頌酥脆帶有純香牛乳甜意"),
    FoodKeyword("鳥取/砂丘", "龜井堂古味花生夾心麵包", "亀井堂 (サンドパン)", "昭和23年創立！鳥取地元無人不曉的傳奇靈魂夾心麵包，復古花生奶油風味"),
    FoodKeyword("松江/出雲", "秋鹿町森林小屋發酵麵包", "パン屋の小屋 (松江手作)", "隱藏在松江近郊森林的高人氣有機發酵麵包，麥香純粹扎實"),
    FoodKeyword("岡山/神戶", "倉敷白壁石窯 Mugi 可頌", "ブーランジェリー ムギ (Mugi)", "倉敷白壁町家地標級老宅石窯麵包店，天然酵母脆皮可頌極致芬芳"),
    FoodKeyword("鳥取/砂丘", "むらかみ漁夫直送海鮮大骨湯食堂", "むらかみ水産 (漁師直営)", "漁夫家族直營大排檔，每天爆量捕撈的猛者蝦與霸氣紅楚蟹味噌湯"),
    FoodKeyword("松江/出雲", "梢庵 湖畔手作司康", "珈琲館 梢庵 (松江自營)", "坐落宍道湖畔的夢幻木屋烘焙，焦糖司康與夕陽絕配"),
    FoodKeyword("境港/米子", "米子 Pandemonium 蔥法棍", "ル・パンデモニウム (米子手作)", "米子手作烘焙傳奇，招牌大蔥培根法棍與開心果生乳圓包"),
    FoodKeyword("城崎/但馬", "いなば鮮魚 漁夫海鮮丼", "いなば鮮魚 (地蔵湯前)", "津居山港清晨直送！老字號魚鋪直營的松葉蟹與肥美青甘魚海鮮丼")
)

val SurvivalCards = listOf(
    // 緊急
    SurvivalCard(
        title = "身體極度不適 / 尋求藥物",
        description = "「我身體很不舒服，請問這附近有藥局或診所嗎？」",
        translation = "体調がとても悪いです。この近くにドラッグストアやクリニックはありますか？",
        category = "緊急"
    ),
    SurvivalCard(
        title = "物品或周遊券遺失",
        description = "「我的火車周遊券/護照好像遺失了，請問能幫我問遺失物諮詢處嗎？」",
        translation = "パスポートとフリーパスを失くしてしまいました。遺失物取扱窓口を教えていただけますか？",
        category = "緊急"
    ),
    SurvivalCard(
        title = "尋求警方協助",
        description = "「我遭遇了緊急突發狀況，請問最近的派出所在哪裡？」",
        translation = "緊急事態です。一番近い交番（こうばん）はどこにありますか？",
        category = "緊急"
    ),
    SurvivalCard(
        title = "緊急幫忙撥打110/119",
        description = "「不好意思，突然遇到了大麻煩，可以用您的電話幫我撥打 110 (警局) 或 119 (救護車) 嗎？」",
        translation = "すみません、大きなトラブルが発生しました。お電話で110番か119番を呼んでいただけないでしょうか？",
        category = "緊急"
    ),

    // 交通
    SurvivalCard(
        title = "詢問乘車月台",
        description = "「請問前往『鳥取』或『米子』方向的列車是在幾號月台搭乘呢？」",
        translation = "すみません、鳥取・米子行きの列車は、何番線ホームから出発しますか？",
        category = "交通"
    ),
    SurvivalCard(
        title = "持 Pass 劃位特急八雲號",
        description = "「不好意思，我想使用 JR Pass 兌換今天去倉敷的『特急八雲號』指定席座位。」",
        translation = "すみません、JRパスを使って、今日の倉敷行き「特急やくも」の指定席を予約したいです。",
        category = "交通"
    ),
    SurvivalCard(
        title = "計程車包車 (外國人特惠)",
        description = "「我想辦理鳥取站外國人專用 3 小時（或 3 小時包車計程車）特惠服務，請問是在哪裡填表辦理？」",
        translation = "鳥取駅の外国人観光客専用「3時間1000円タクシー」（現在の割引プラン）の申し込みはどこですか？",
        category = "交通"
    ),
    SurvivalCard(
        title = "錯過最後一班電車 / 巴士",
        description = "「我好像不小心錯過了最後一班末班車，請問這附近有推薦能預約的計程車或就近住宿點嗎？」",
        translation = "終電（最終バス）を逃してしまいました。近くにタクシー乗り場や、今日泊まれるホテルはありますか？",
        category = "交通"
    ),
    SurvivalCard(
        title = "巴士交通卡付款諮詢",
        description = "「請問這台巴士可以直接感應 ICOCA (或其他交通卡/電子錢包) 付款嗎？還是必須抽整理券投現？」",
        translation = "このバスはICOCAなどの交通系ICカードが使えますか？それとも整理券を取って現金払いですか？",
        category = "交通"
    ),

    // 餐飲
    SurvivalCard(
        title = "點餐肉量加大",
        description = "「我要點這個，肉越多越好，能幫我做額外加肉（付費）的服務嗎？」",
        translation = "これをお願いします。お肉は多めで、トッピング（有料追加）をお願いできますか？",
        category = "餐飲"
    ),
    SurvivalCard(
        title = "飲食限制 (不吃蔥/蒜/洋蔥)",
        description = "「因為我體質不能吃任何蔥類、大蒜或洋蔥，請問點餐的這份餐點可以完全去蔥、去蒜製作嗎？」",
        translation = "ねぎ、にんにく、玉ねぎがアレルギーで食べられません。これらを全て抜いて調理していただけますか？",
        category = "餐飲"
    ),
    SurvivalCard(
        title = "詢問店內招牌 / 推薦菜色",
        description = "「這是我第一次來貴店，請問有最推薦的招牌菜（名物料理）或人氣品項嗎？」",
        translation = "ここに来るのは初めてです。お店のいちおしメニューや、一番人気の名物料理はどれですか？",
        category = "餐飲"
    ),
    SurvivalCard(
        title = "希望分開結帳",
        description = "「不好意思，我們想要分開結帳（AA制），請問可以各自刷卡或付款嗎？」",
        translation = "お会計は別々（ばらばら）でお願いできますか？",
        category = "餐飲"
    ),
    SurvivalCard(
        title = "詢問拍照許可",
        description = "「請問可以對店內裝潢或餐點拍照攝影嗎？我會小心不拍攝到其他客人的臉部。」",
        translation = "店内の写真や料理を撮影してもよろしいですか？他のお客様が写らないように配慮します。",
        category = "餐飲"
    ),

    // 購物
    SurvivalCard(
        title = "辦理免稅手續 (Tax Free)",
        description = "「請問這裡有提供免稅或者是退稅的服務嗎？我有隨身攜帶蓋有入境章的實體護照。」",
        translation = "こちらのお店は免税手続き（Tax-Free）が可能ですか？パスポートを持っています。",
        category = "購物"
    ),
    SurvivalCard(
        title = "尋找當地名物伴手禮",
        description = "「請問這附近有賣二十世紀梨、白兔饅頭，或是在地地酒等山陰特產的伴手禮商店嗎？」",
        translation = "この近くに、二十世紀梨や因幡の白うさぎなど、地元の特産品を販売しているお土産店はありますか？",
        category = "購物"
    ),
    SurvivalCard(
        title = "借用試衣間試穿",
        description = "「這款衣服我很中意，請問能讓我使用試衣間試穿看看嗎？」",
        translation = "この服を試着（しちゃく）してみたいのですが、試着室をお借りできますか？",
        category = "購物"
    ),
    SurvivalCard(
        title = "詢問是否有全新的乾淨庫存",
        description = "「不好意思，這件商品還有除了展示陳列品之外的全新非拆封庫存新貨嗎？」",
        translation = "すみません、これは展示品だけですか？新しい未開封の在庫はありますか？",
        category = "購物"
    ),

    // 住宿
    SurvivalCard(
        title = "入住前/退房後寄存行李",
        description = "「我想要在入住登記前（或退房之後）暫時寄存我的大件隨身行李，請問櫃檯可以代存嗎？」",
        translation = "チェックイン前（またはチェックアウト後）に、荷物をフロントで預かっていただけますか？",
        category = "住宿"
    ),
    SurvivalCard(
        title = "索取城崎溫泉外湯巡禮 Pass",
        description = "「請問辦理入住後，旅社會提供城崎溫泉七大外湯巡禮專用的數位條碼卡（ゆめぱ）嗎？」",
        translation = "チェックイン後に、城崎温泉の外湯めぐり用デジタルパスポート（ゆめぱ）はいただけますか？",
        category = "住宿"
    ),
    SurvivalCard(
        title = "借用房間加濕器 / 空調設定",
        description = "「房間內的空氣感覺有點乾燥，請問旅店可以借用一台房間用的加濕器給我們嗎？」",
        translation = "客室が乾燥しているのですが、加湿器（かしつき）を一台お借りすることはできますか？",
        category = "住宿"
    ),
    SurvivalCard(
        title = "延遲一小時退房諮詢",
        description = "「請問如果我想要延遲退房一小時（Late Check-out），需要額外補付多少日圓的手續代價？」",
        translation = "チェックアウト時間を1時間ほど延長することは可能ですか？その場合、追加料金はいくらですか？",
        category = "住宿"
    ),

    // 住宿 & 自訂
    SurvivalCard(
        title = "車站置物櫃全滿求助",
        description = "「車站的所有置物櫃都塞滿了。請問這附近還有其他提供行李手動快遞寄放、或者是人工寄存的地方嗎？」",
        translation = "駅のコインロッカーが全て一杯です。この周辺で手荷物を一時預かりしてくれる場所はありますか？",
        category = "住宿"
    ),
    SurvivalCard(
        title = "一鍵詢問 Wi-Fi 密碼",
        description = "「不好意思，請問這間飯店/店家的免費公共無線上網（Wi-Fi）帳號和登入密碼是什麼？」",
        translation = "すみません、こちらの無料Wi-FiのSSIDとパスワードを教えていただけますか？",
        category = "住宿"
    ),
    SurvivalCard(
        title = "請櫃檯或店家代叫計程車",
        description = "「不好意思，這附近不太容易招到計程車，可以為我們打電話預約一台普通一般計程車來接送嗎？」",
        translation = "すみません、この近くでタクシーが捕まりにくいので、一台呼んで（配車して）いただけますか？",
        category = "住宿"
    ),

    // 地名 (重要交通地標與旅遊景點)
    SurvivalCard(
        title = "鳥取砂丘 (Tottori Sakyu)",
        description = "「請問前往『鳥取砂丘』的巴士要在幾號站牌搭乘？」",
        translation = "すみません、鳥取砂丘（とっとりさきゅう）行きのバスは、何番乗り場ですか？",
        category = "地名"
    ),
    SurvivalCard(
        title = "出雲大社 (Izumo Taisha)",
        description = "「我想去『出雲大社』，請問需要搭乘一畑電車在哪一站轉乘？」",
        translation = "出雲大社（いずもたいしゃ）へ行きたいのですが、一畑電車（いちばたでんしゃ）のどこで乗り換えればいいですか？",
        category = "地名"
    ),
    SurvivalCard(
        title = "境港妖怪街 (Sakaiminato / Mizuki Shigeru Road)",
        description = "「請問水木茂妖怪一條街（境港）是搭乘JR境線到終點站嗎？」",
        translation = "水木しげるロード（境港駅）へは、JR境線（さかいせん）の終点まで乗ればいいですか？",
        category = "地名"
    ),
    SurvivalCard(
        title = "足立美術館 (Adachi Art Museum)",
        description = "「請問從JR安來站出發到『足立美術館』的免費接駁車，最早是幾點發車？」",
        translation = "JR安来（やすぎ）駅から足立美術館（あだちびじゅつかん）への無料シャトルバスの始発（しはつ）は何時ですか？",
        category = "地名"
    ),
    SurvivalCard(
        title = "皆生溫泉 (Kaike Onsen)",
        description = "「我想去『皆生溫泉』，請問是在米子站前搭乘往皆生溫泉方向的公車嗎？」",
        translation = "皆生温泉（かいけおんせん）へ行きたいのですが、米子駅前から皆生温泉行きのバスに乗ればいいですか？",
        category = "地名"
    ),
    SurvivalCard(
        title = "倉敷美觀地區 (Kurashiki Bikan)",
        description = "「請問前往『倉敷美觀地區』的歷史小巷走這條路對嗎？」",
        translation = "倉敷美観地区（くらしきびかんちく）の古い町並みへは、この道（みち）で合っていますか？",
        category = "地名"
    ),
    SurvivalCard(
        title = "城崎溫泉 (Kinosaki Onsen)",
        description = "「我們今天要在『城崎溫泉』辦理入住，請問車站旁有觀光協會的免費行李轉運服務嗎？」",
        translation = "今日、城崎温泉（きのさきおんせん）に宿泊しますが、駅前の観光協会（かんこうきょうかい）で手荷物配送サービスはありますか？",
        category = "地名"
    ),
    SurvivalCard(
        title = "宍道湖 (Lake Shinji)",
        description = "「請問『宍道湖』的夕陽觀賞露台（Sunset Terrace）走過去要多久？」",
        translation = "宍道湖（しんじこ）の夕日（ゆうひ）テラスまでは、歩いてどのくらいかかりますか？",
        category = "地名"
    ),
    SurvivalCard(
        title = "江島大橋 (Eshima Ohashi)",
        description = "「請問傳說中那座像過山車般的『江島大橋』，是在境港站還是松江站搭公車過去比較近？」",
        translation = "ベタ踏み坂として有名な江島大橋（えしまおおはし）へは、境港駅と松江駅のどちらからバスに乗る方が近いですか？",
        category = "地名"
    ),

    // 單字 (實用基礎自助旅行詞彙)
    SurvivalCard(
        title = "指定席 vs. 自由席 (Reserved Seats)",
        description = "「指定席（reserved seat） / 自由席（non-reserved seat）」",
        translation = "指定席（していせき）をもらえますか？ / 自由席（じゆうせき）はどの車両（しゃりょう）ですか？",
        category = "單字"
    ),
    SurvivalCard(
        title = "公車整理券 (Bus ticket coupon)",
        description = "「整理券（せいりけん）- 日本公車從後門上車時抽取的里程憑證紙條」",
        translation = "バスに乗る時、後ろのドアから整理券（せいりけん）を取ってください。",
        category = "單字"
    ),
    SurvivalCard(
        title = "寄物櫃 / 寄行李 (Coin Locker)",
        description = "「コインロッカー（Coin locker / 置物櫃） / 手荷物預かり所（行李託運處）」",
        translation = "コインロッカーはどこですか？手荷物預かり（てにもつあずかり）はありますか？",
        category = "單字"
    ),
    SurvivalCard(
        title = "外湯巡禮 (Onsen hopping / Baths)",
        description = "「外湯めぐり（そとゆめぐり - 城崎溫泉著名的七大公共浴場巡禮泡湯）」",
        translation = "外湯めぐり（そとゆめぐり）のフリーパス（ゆめぱ）はありますか？",
        category = "單字"
    ),
    SurvivalCard(
        title = "特產伴手禮 (Local specialty / Souvenir)",
        description = "「お土産（おみやげ - 伴手禮） / 特産品（とくさんひん - 特產）」",
        translation = "この地方（ちほう）の特産品（とくさんひん）やお土産（おみやげ）を買いたいです。",
        category = "單字"
    ),
    SurvivalCard(
        title = "大名物特色菜 (Famous item)",
        description = "「名物（めいぶつ - 在地名產美味） / 郷土料理（きょうどりょうり - 地方特色媽媽風味菜）」",
        translation = "このお店の「名物（めいぶつ）」は何ですか？郷土料理（きょうどりょうり）はありますか？",
        category = "單字"
    ),
    SurvivalCard(
        title = "退稅免稅 (Tax Free)",
        description = "「免稅（めんぜい - Tax-free 辦理免稅退稅服務）」",
        translation = "免税手続き（めんぜいてつづき）をお願いできますか？",
        category = "單字"
    ),

    // 對話 (常見互動生存對話口訣)
    SurvivalCard(
        title = "下車巴士到站提醒 (Getting Off)",
        description = "「請問這班公車有到鳥取砂丘嗎？到站時可以請您提醒我一下嗎？」",
        translation = "このバスは鳥取砂丘に行きますか？到着したら教えていただけますか？",
        category = "對話"
    ),
    SurvivalCard(
        title = "換結緣5日圓硬幣 (Coin Exchange)",
        description = "「不好意思，我想去出雲大社參拜，可以麻煩您幫我換一些『5日圓』（發音同『結緣』）的硬幣嗎？」",
        translation = "すみません、出雲大社でお参りをしたいので、五円玉（ごえんだま）に両替できますか？",
        category = "對話"
    ),
    SurvivalCard(
        title = "諮詢備用雨備景點 (Rain backup recommendation)",
        description = "「因為今天雨下得很大，請問這附近有什麼室內推薦的博物館或備用景點嗎？」",
        translation = "大雨（おおあめ）が降っているので、この近くでおすすめの室内観光地や美術館はありますか？",
        category = "對話"
    ),
    SurvivalCard(
        title = "飯店接駁車預約諮詢 (Hotel shuttle bus)",
        description = "「你好，我是今天預計入住的旅客。請問飯店在火車站有免費接駁車可以來載我們嗎？」",
        translation = "こんにちは、今日宿泊予定の者ですが、駅からの無料送迎バス（シャトルバス）はありますか？",
        category = "對話"
    ),
    SurvivalCard(
        title = "外語/中文/帶圖菜單索取 (Menu with photos)",
        description = "「不好意思，請問店家有提供中文菜單、英文菜單，或是附帶圖片的菜單嗎？」",
        translation = "すみません、中国語・英語・または写真付き（しゃしんつき）のメニューはありますか？",
        category = "對話"
    ),

    // 地名 (新增)
    SurvivalCard(
        title = "米子站 (Yonago Station)",
        description = "「請問往皆生溫泉或境港的公車，是在米子車站的幾號站牌搭乘呢？」",
        translation = "米子駅（よなごえき）のバス乗り場で、皆生温泉や境港行きは何番ですか？",
        category = "地名"
    ),
    SurvivalCard(
        title = "姬路城 (Himeji Castle)",
        description = "「我想去姬路城，請問這台新幹線或快速火車有停靠姬路站嗎？」",
        translation = "姫路城（ひめじじょう）へ行きたいのですが、この新幹線や快速電車は姫路駅に止まりますか？",
        category = "地名"
    ),
    SurvivalCard(
        title = "由志園 (Yuushien)",
        description = "「請問從松江站前往由志園（看牡丹與庭園）的公車班次多嗎？」",
        translation = "松江駅から由志園（ゆうしえん）行きのバスは、本数がたくさんありますか？",
        category = "地名"
    ),
    SurvivalCard(
        title = "浦富海岸 (Uradome Coast)",
        description = "「我想去浦富海岸體驗觀光遊覽船，請問要在哪裡買票搭船？」",
        translation = "浦富海岸（うらどめかいがん）の島めぐり遊覧船に乗りたいのですが、切符売り場と乗り場はどこですか？",
        category = "地名"
    ),

    // 單字 (新增)
    SurvivalCard(
        title = "入湯稅 (Onsen Bath Tax)",
        description = "「入湯税（にゅうとうぜい）- 在日本溫泉旅館住宿時，通常需現場額外支付的每人每天150日圓溫泉稅」",
        translation = "日本の温泉旅館に宿泊する際、現地で別途支払う必要がある大人的入湯税（150円程度）です。",
        category = "單字"
    ),
    SurvivalCard(
        title = "領收書 / 收據 (Receipt / Proof of Payment)",
        description = "「領収書（りょうしゅうしょ）- 用於正式付款證明的收據，而非一般的消費明細發票碼」",
        translation = "領収書（りょうしゅうしょ）をいただけますか？宛名は「ACME」でお願いします。",
        category = "單字"
    ),
    SurvivalCard(
        title = "手荷物預かり所 (Luggage Storage)",
        description = "「手荷物預かり所（てにもつあずかりしょ）- 人工寄放大型行李的櫃檯」",
        translation = "手荷物預かり所（てにもつあずかりしょ）はどこですか？一個いくらですか？",
        category = "單字"
    ),
    SurvivalCard(
        title = "充電插座 (Power Outlet)",
        description = "「コンセント（Power outlet）- 手機或電腦充電需要使用的牆面電源插座」",
        translation = "すみません、スマホを充電したいのですが、自由に使えるコンセントはありますか？",
        category = "單字"
    ),

    // 對話 (新增)
    SurvivalCard(
        title = "詢問巴士末班車 (Asking for the last bus)",
        description = "「不好意思，請問今天從這景點回火車站的『最後一班公車』是幾點幾分發車？」",
        translation = "すみません、ここから駅に戻る「最終バス」の時間は何時何分ですか？",
        category = "對話"
    ),
    SurvivalCard(
        title = "詢問能否當天用餐 (Walk-in inquiry)",
        description = "「不好意思，我們沒有事先預約，請問今天晚上還有兩位用餐的空位（Walk-in）嗎？」",
        translation = "すみません、予約（よやく）をしていないのですが、今夜2名で食事できる席はありますか？",
        category = "對話"
    ),
    SurvivalCard(
        title = "詢問飯店大浴場時間 (Public bath hours)",
        description = "「請問飯店的大浴場與露天溫泉在哪個樓層？晚上最晚開放到幾點鐘呢？」",
        translation = "すみません、大浴場（だいよくじょう）と露天風呂はどこにありますか？夜は何時まで入れますか？",
        category = "對話"
    ),
    SurvivalCard(
        title = "詢問最近的便利商店 (Nearest convenience store)",
        description = "「不好意思，請問這附近最近的便利商店走路要走多久？」",
        translation = "すみません、この近くで一番近いコンビニは、歩いてどのくらいですか？",
        category = "對話"
    ),
    SurvivalCard(
        title = "詢問雨傘借用 (Umbrella loan)",
        description = "「突然下起了大雨，請問飯店/店家有提供免費借用或購買雨傘的服務嗎？」",
        translation = "突然の雨ですが、傘（かさ）の貸し出しや販売をしていただくことはできますか？",
        category = "對話"
    )
)

// ================= EXPLORE LANDMARKS & FOOD BACKUPS =================

val ExploreSpots = listOf(
    ExploreSpot(
        category = "景點",
        region = "城崎/但馬",
        name = "城崎溫泉 外湯巡禮",
        jpName = "外湯めぐり (七大外湯)",
        desc = "城崎溫泉代表性的特色：一之湯、御所之湯、柳湯等七大外湯。每座屋舍各具療癒神效、神廟庭園景致與露天山景池。",
        address = "兵庫県豊岡市城崎町湯島",
        website = "https://kinosaki-spa.gr.jp/",
        alternativeNote = "💡 備案提醒：若某個特定外湯（如人氣偏高的「御所之湯」）遇例行定休、日常清潔保養，可直接簡便步行3分鐘改往鄰近有獨立洞窟溫泉特色且有遮雨廊道的「一之湯」，或特色「柳湯」辦理替代。推薦購買一日外湯券最划算！"
    ),
    ExploreSpot(
        category = "景點",
        region = "城崎/但馬",
        name = "城崎溫泉纜車",
        jpName = "城崎温泉ロープウェイ",
        desc = "乘著古雅纜車緩緩登上大師山山頂，俯瞰城崎溫泉街的靜謐柳樹河渠美景，甚至有機會遠眺日本海波瀾。",
        address = "兵庫県豊岡市城崎町湯島806-1",
        phone = "0796-32-3300",
        website = "http://www.kinosaki-ropeway.co.jp/",
        alternativeNote = "💡 備案提醒：若遇強風、暴雨或落雷天氣，纜車會主動停止運行。推薦改在山腳下的「溫泉寺本堂」或「藥師源泉」旁租用自行車、在溫泉街中繼點泡免費足湯，或是在「極樂寺」欣賞美麗的枯山水庭園避雨。"
    ),
    ExploreSpot(
        category = "園區",
        region = "城崎/但馬",
        name = "城崎海洋世界",
        jpName = "城崎マリンワールド",
        desc = "一邊面對壯闊的日本海，一邊體驗釣竹莢魚樂趣、現炸現吃，還能觀看企鵝散步及海豚主劇場表演，是兼備知識與趣味的人氣大水族園區。",
        address = "兵庫県豊岡市瀬戸1090",
        phone = "0796-28-2300",
        website = "https://marineworld.seazoo.co.jp/",
        alternativeNote = "💡 備案提醒：強風大雨時部分戶外海豚與海獸互動秀可能移至遮篷區。但館內各主展館、室內巨型水槽展示、以及最夯的「釣竹莢魚體驗（附設油炸攤口直接裹粉炸）」均為室內，可正常進行，完全是極佳的晴雨兩用備案景點！"
    ),
    ExploreSpot(
        category = "食物",
        region = "城崎/但馬",
        name = "おけしょう鮮魚 海中苑 (本店)",
        jpName = "おけしょう鮮魚の海中苑",
        desc = "溫泉街名氣最高、規模最大的鮮魚鋪直營食堂。一樓是海鮮攤商，二樓則是高人氣海鮮丼餐廳，海膽、鮮蝦、鮭魚卵等海鮮滿溢爆發。",
        address = "兵庫県豊岡市城崎町湯島132",
        phone = "0796-29-4832",
        website = "http://www.okesyo.co.jp/kaichuen/",
        alternativeNote = "💡 備案提醒：若本店遇排隊人潮極盛、或週二例休，可直接步行1-2分鐘改到「站前店 (駅前店)」碰碰運氣，或改去溫泉街上高口碑的「地藏湯前 魚鋪食堂」、或去「味樂 (Miraku)」大眾食堂品嚐海鮮定食。"
    ),
    ExploreSpot(
        category = "食物",
        region = "城崎/但馬",
        name = "但馬牛燒肉 いろり",
        jpName = "局但馬牛炭火焼 いろり (Irori)",
        desc = "緊鄰溫泉街中心、充滿傳統日式囲炉裏溫馨感的老宅燒肉店。主打頂級但馬黑毛和牛，油脂分佈完美多汁，炭火慢烤香氣濃厚。",
        address = "兵庫県豊岡市城崎町湯島132-1",
        phone = "0796-32-2111",
        alternativeNote = "💡 備案提醒：通常僅開放晚餐且常客滿。若無預約或遇週四例休，推薦改預約或直接前往「但馬牛排茶屋 三國 (Mikuni)」單點和牛排；或改往街上老字號居酒屋「味樂 (Miraku)」品嚐但馬牛烏龍麵與烤牛肉串。"
    ),
    ExploreSpot(
        category = "小吃",
        region = "城崎/但馬",
        name = "但馬牛可樂餅 (烤包坊)",
        jpName = "但馬牛コロッケ (焼き包子)",
        desc = "外皮炸至金黃酥脆，內裹極其綿密細緻的馬鈴薯泥與鮮嫩多汁的但馬牛肉碎屑，是城崎人手一個的極致街頭暖心點心。",
        address = "兵庫県豊岡市城崎町湯島82",
        alternativeNote = "💡 備案提醒：若傍晚前售罄或店家沒開，推薦改往對街的著名魚漿老字號「汸臼庵」購買高人氣現蒸、多汁燙口的手工魚漿串（例如章魚或起司口味），同樣絕配！"
    ),
    ExploreSpot(
        category = "小吃",
        region = "城崎/但馬",
        name = "圓山菓寮 湯熟布丁",
        jpName = "円山菓寮 (湯あがりプリン)",
        desc = "溫泉街名物布丁。使用特選濃郁牛乳與雞蛋烤製，口感宛如絲綢般滑嫩，淋上微苦的焦糖醬，堪稱泡湯後的夢幻甜點。",
        address = "兵庫県豊岡市城崎町湯島83",
        alternativeNote = "💡 備案提醒：每日純手工產量有限，如遇熱銷提早售完，隔壁不遠處的「城崎ジェラートカフェ Chaya」同樣提供頂級手工布丁、高水準的義式雙色冰淇淋，以及溫泉軟霜淇淋！"
    ),
    ExploreSpot(
        category = "景點",
        region = "鳥取/砂丘",
        name = "鳥取砂丘",
        jpName = "鳥取砂丘 (とっとりさきゅう)",
        desc = "日本最大級的起伏沙丘，面向日本海，風與細沙共同雕琢出的「風紋」大自然鬼斧神工，登上最高處「馬之背」可獨享海天一色。",
        address = "鳥取県鳥取市福部町湯山2164-661",
        website = "https://www.tottori-guide.jp/sakyu/",
        alternativeNote = "💡 備案提醒：沙丘為無遮蔽純室外。若遇狂風驟雨、惡劣颱風或烈日高溫沙子燙腳，絕對不宜勉強攀登。推薦改走旁邊步行3分鐘的「砂之美術館」（世界唯一全年展出巨型沙雕的室內博物館），可不受風雨影響，或改至「砂丘會館」內採購伴手禮。"
    ),
    ExploreSpot(
        category = "景點",
        region = "鳥取/砂丘",
        name = "白兔神社",
        jpName = "白兎神社 (はくとじんじゃ)",
        desc = "因日本神話「因幡之白兔」聞名的結緣聖地。社內有可愛的兔子石雕群、可投入洗手池的「結緣石」，面臨碧藍的白兔海岸。",
        address = "鳥取県鳥取市白兎603",
        phone = "0857-59-0047",
        alternativeNote = "💡 備案提醒：神社參道與洗手池、白兔海岸周邊都在戶外。若降雨過大，推薦避雨於一旁的神社入口綜合商場「道の駅 神話の里 白うさぎ」，內有大浴場、白兔主題和菓子茶屋，以及優質的特產名酒、二十世紀梨伴手禮展示區。"
    ),
    ExploreSpot(
        category = "園區",
        region = "鳥取/砂丘",
        name = "浦富海岸 遊覽船",
        jpName = "浦富海岸島めぐり遊覧船",
        desc = "搭乘遊覽船穿梭於世界地質公園，飽覽高透明度近乎水晶藍的「岩美藍」海水，以及奇岩怪石、海蝕洞構成的壯麗斷崖景色。",
        address = "鳥取県岩美郡岩美町大谷2182",
        phone = "0857-73-1212",
        website = "https://www.yourun1000.com/",
        alternativeNote = "💡 備案提醒：海面風浪大、雨霧濃厚時「遊覽船會絕對停航」（尤其是秋季到春季）。若停航，建議改至乘船碼頭附設的「碼頭食堂 (島めぐり食堂)」品嚐限定墨魚汁霜淇淋或現烤大海螺，或改走高CP值的鳥取市區歷史散步：登頂「久松山（鳥取城跡）」或去「仁風閣」洋樓休整。"
    ),
    ExploreSpot(
        category = "園區",
        region = "鳥取/砂丘",
        name = "大江之鄉自然牧場",
        jpName = "大江の郷自然牧場 ココガーデン",
        desc = "隱藏在八頭町山林之中的自然永續牧場，主打天美卵製作的超人氣蛋製品。其空氣感「舒芙蕾厚鬆餅」口感輕柔如雲朵，遠近馳名。",
        address = "鳥取県八頭郡八頭町下野110",
        phone = "0570-077-505",
        website = "https://www.oenosato.com/",
        alternativeNote = "💡 備案提醒：因在山中，大雨或路面結冰時巴士和自駕不便。且週末排隊常多達 120-180 分鐘。若時間不允許或交通不便，可以直接在「鳥取車站北口」的「樂市 (Omiyage Raichi)」購買其附屬的大江之鄉手工熟布丁、雞蛋糕捲與曲奇，滋味同樣頂級。"
    ),
    ExploreSpot(
        category = "食物",
        region = "鳥取/砂丘",
        name = "鯛喜 海鮮丼",
        jpName = "鯛喜 (たいき)",
        desc = "位於鳥取砂丘入口處，被無數遊客奉為山陰最好吃海鮮丼前三名。盛裝滿滿剛從賀露港捕撈的十幾種旬鮮厚切海鮮，視覺與口感兼備。",
        address = "鳥取市福部町湯山2164-449",
        phone = "0857-26-3111",
        alternativeNote = "💡 備案提醒：此店「每日限額、純午餐時段、且強烈要求預約」，臨時到訪幾乎100%鎩羽而歸。若未預約或客滿，可徒步2分鐘去主道路上的「砂丘會館 觀景餐廳」品嚐高CP值的飛魚竹輪麵、砂丘咖哩；或直接開車10分鐘直奔「賀露魚市場 (かろいち)」，其中的海鮮食堂「賀露幸」或「市場食堂」海鮮丼份量驚人、無須繁複預約。"
    ),
    ExploreSpot(
        category = "食物",
        region = "鳥取/砂丘",
        name = "たくみ割烹店",
        jpName = "たくみ割烹店 (Takumi)",
        desc = "由日本民藝之父所創辦，店內桌椅、筷子至盛盤全部是手工精美的鳥取民藝品。招牌是頂級「鳥取和牛」牛骨鍋底和牛咖哩，滋味深邃沉穩。",
        address = "鳥取県鳥取市栄町653",
        phone = "0857-26-6355",
        alternativeNote = "💡 備案提醒：週一與特定例休時，常會有不少老饕撲空。若遇到公休，推薦改往附近的「烤肉 藥師」或「燒肉 炭藏」，它們同樣能提供性價比和肉質皆為頂點的鳥取黑毛和牛燒肉，炭火直火烤製、肉汁香脆撲鼻。"
    ),
    ExploreSpot(
        category = "小吃",
        region = "鳥取/砂丘",
        name = "二十世紀梨霜淇淋",
        jpName = "二十世紀梨ソフトクリーム",
        desc = "將鳥取特產代表生果「二十世紀梨」果汁與純生乳完美糅合，帶有高雅的水果酸甜，果香芬芳、沁人心脾，泡完湯或吹完海風必吃。",
        address = "鳥取市福部町湯山2164 (砂丘會館內)",
        alternativeNote = "💡 備案提醒：若砂丘會館歇業，對面的「砂丘會館 站前售票處」和側邊的「砂丘見晴展望台中心」均設有直營外賣窗口。如果是冬天太冷不想吃冰，可點熱騰騰的「飛魚竹輪串」或「牛骨高湯小麥饅頭」，全身立刻暖和起來。"
    ),
    ExploreSpot(
        category = "景點",
        region = "境港/米子",
        name = "水木茂之路 (妖怪街道)",
        jpName = "水木しげるロード",
        desc = "《鬼太郎》作者水木茂的故鄉代表景點。整條街排列著精緻的青銅妖怪雕像，路燈全是「眼球老爹」造型，周邊妖怪郵筒有特殊鬼太郎郵戳。",
        address = "鳥取県境港市大正町",
        alternativeNote = "💡 備案提醒：大雨滂沱時雖然不便在戶外漫遊，但整條街道「設有完整的鋼瓦商店街雨篷庇護」，撐雨傘仍算舒適。若雨勢極大，可直奔參觀「水木茂紀念館」，內部冷氣與暖氣齊備，是妖怪文化愛好者的頂級避風港。"
    ),
    ExploreSpot(
        category = "園區",
        region = "境港/米子",
        name = "水木茂紀念館",
        jpName = "水木しげる記念館",
        desc = "全新落成裝修的互動紀念館。展示水木茂老師的一生親筆手稿、鬼太郎世界觀展示、以及日本妖怪立體展示屋。非常具有視覺張力與聲光效果。",
        address = "鳥取県境港市本町5",
        phone = "0859-42-2171",
        website = "https://mizuki.sakaiminato.net/",
        alternativeNote = "💡 備案提醒：若巧遇特展保養、休館、或是現場門票預約全滿，推薦改走斜對面的「妖怪玩具博物館」，裡頭收藏大量復古特攝與妖怪主題玩具；或去擁有300年歷史的「千代結酒造 (千代むすび)」來杯限定清酒冰咖啡舒緩情緒。"
    ),
    ExploreSpot(
        category = "園區",
        region = "境港/米子",
        name = "大成 鳥取花迴廊",
        jpName = "とっとり花回廊",
        desc = "日本最大級的植物花卉公園。以雄偉的「大山」為背景，擁有巨型玻璃温室與全年繁密盛開的百合花等各季奇花異草，風光旖旎。",
        address = "鳥取県南部町鶴田110",
        phone = "0859-48-3030",
        website = "http://www.tottorihanakairou.or.jp/",
        alternativeNote = "💡 備案提醒：如遇梅雨或陰雨不定，這座花園恰恰具備「日本最頂級的 1 公里加蓋高架環格圓形遊覽迴廊」，頂棚完全能百分百防風抗雨！完全不需擔心溼鞋、可乾爽地欣賞在雨中格外嬌豔的漫山花卉！"
    ),
    ExploreSpot(
        category = "食物",
        region = "境港/米子",
        name = "お食事処 かいがん",
        jpName = "お食事処 かいがん (Kaigan)",
        desc = "境港漁港防波堤旁的超硬派軍風海鮮食堂。主打分量驚人的紅楚蟹全姿蒸，以及新鮮捕撈的多脂海鮮蓋飯，價格實惠豪邁。",
        address = "鳥取県境港市昭和町9-20",
        phone = "0859-42-4414",
        website = "http://www.kaigan-m.com/",
        alternativeNote = "💡 備案提醒：因早上7點就開，下午食材提早賣完便打烊，週四多有定休。如客滿，可以改前往1.5公里外的「境港水產物直賣中心 (境港さかなセンター)」，市場攤販提供代客現煮大蟹服務，配碗大碗公蟹肉湯，物美價廉更自由。"
    ),
    ExploreSpot(
        category = "小吃",
        region = "境港/米子",
        name = "大山白玫瑰牛乳霜淇淋",
        jpName = "白バラ牛乳ソフトクリーム",
        desc = "山陰米子/境港地區最高人氣的冰品！源自鳥取豪放大山的大山乳業，乳脂純度與香氣全日本前三名，入口如融雪般甜美純粹。",
        address = "鳥取県境港市大正町 (境港車站附近伴手禮商街)",
        alternativeNote = "💡 備案提醒：若路過店鋪發現時間太晚打烊，不要氣餒！在山陰的任何一家 7-11、FamilyMart 或 ローソン (Lawson) 便利商店的乳品冷藏展示櫃中，均有販售包裝精美的「白玫瑰純牛奶」、「白玫瑰咖啡」以及口感細緻的「大山玫瑰生乳烤布丁」，甜度同樣滿分！"
    ),
    ExploreSpot(
        category = "景點",
        region = "松江/出雲",
        name = "出雲大社",
        jpName = "出雲大社 (いずもおおやしろ)",
        desc = "日本神話中大國主大神之居所，掌管全日本所有善緣的至高神社。神樂殿懸掛著重達 5.2 噸的「巨型大注連繩」，氣勢磅薄神聖。",
        address = "島根県出雲市大社町杵築東195",
        phone = "0853-53-3100",
        website = "https://izumooyashiro.or.jp/",
        alternativeNote = "💡 備案提醒：出雲大社腹地寬廣多為砂石或戶外泥地，遇大雨或落雷極其狼狽。若逢暴雨，應立即折返。推薦改入大社正前方 150 米處、設計感超凡的「島根縣立古代出雲歷史博物館」，內部全部是室內展區，有壯觀的三大黃金巨大神社柱複製品，極具震撼感且能溫馨躲雨。"
    ),
    ExploreSpot(
        category = "景點",
        region = "松江/出雲",
        name = "國寶 松江城",
        jpName = "松江城 (まつえじょう)",
        desc = "日本僅存12座天守閣之一（列為國寶五城）。黑白相間的厚重桃山風格外觀，因飛簷酷似飛鳥展翅，又被雅稱叫「千鳥城」，登頂能俯瞰宍道湖。",
        address = "島根県松江市殿町1-5",
        phone = "0852-21-4030",
        website = "https://www.matsue-castle.jp/",
        alternativeNote = "💡 備案提醒：天守內部全為極其陡峭的古老窄木梯，對年長者、孩童或膝蓋不適者頗為吃力。若體力不夠或大雨，不推薦登天守。可直接改成在松江城外側碼頭，搭乘備有遮頂（冬季甚至有暖桌）的「堀川巡遊護城河船（堀川めぐり遊覧船）」，在船上悠閒搖晃，欣賞松江城池別有一番風雅！"
    ),
    ExploreSpot(
        category = "園區",
        region = "松江/出雲",
        name = "足立美術館",
        jpName = "足立美術館 (Adachi)",
        desc = "連續二十年榮獲「日本第一日式枯山水庭園」金獎。以山景為借景，沙石與翠松交織，完美將名畫與園林融為一體，如詩如畫。",
        address = "島根県安來市古川町320",
        phone = "0854-28-7111",
        website = "https://www.adachi-museum.or.jp/",
        alternativeNote = "💡 備案提醒：許多人擔心下雨天去足立不美，事實上，足立美術館是「100%全景大落地窗室內觀賞設計」！雨打翠竹、沙石潤濕後的山嵐景色，空靈與清幽程度比大晴天有過之而無不及。完全是山陰最完美的「雨天超級神之備案」！"
    ),
    ExploreSpot(
        category = "食物",
        region = "松江/出雲",
        name = "出雲蕎麥 八雲 本店",
        jpName = "出雲そば 八雲",
        desc = "出雲大社主參道旁代表性的割子蕎麥麵老店。三層朱紅漆圓盒盛裝，口感扎實筋道、帶有深沉甘甜的特製濃郁醬汁與山藥碎。",
        address = "島根県出雲市大社町杵築東276-1",
        phone = "0853-53-0257",
        alternativeNote = "💡 備案提醒：若八雲因旅客過多狂排2小時、或是週四例休，推薦步行3分鐘前往同在大社正前方的「田中屋 (Tanaka-ya)」或「荒木屋 (Araki-ya)」蕎麥老鋪。他們的甘口秘製醬汁、手打蕎麥同樣具有百年傳承，性價比極高，不塞車！"
    ),
    ExploreSpot(
        category = "小吃",
        region = "松江/出雲",
        name = "出雲善哉紅豆湯圓",
        jpName = "出雲ぜんざい (神門通り)",
        desc = "相傳「善哉（Zenzai）」一詞源於出雲的「神在 (Jinzai)」。黏糯微焦的炙烤小湯圓（糯米糰子），配上日本頂級大納言紅豆熬製的濃郁甜湯，甜入心脾。",
        address = "島根県出雲市大社町杵築南840-1 (神門通)",
        alternativeNote = "💡 備案提醒：若神門通上店家早早關門，推薦去隔壁的「星巴克 出雲大社店」。其店面融入出雲勾玉神話設計，二樓更是大面落地窗直面出雲大社參道，這裡常年售有融合和風與現代感的抹茶拿鐵以及出雲限定手工勾玉馬克杯，歇腳避雨俱佳。"
    ),

    // === 新增在地私房/非連鎖 餐廳與麵包店 ===
    ExploreSpot(
        category = "小吃",
        region = "城崎/但馬",
        name = "Bakery Cafe Bloom",
        jpName = "ベーカリーカフェ ブルーム",
        desc = "城崎溫泉與豐岡地區享有盛譽的在地小黃木屋手作麵包烘焙坊。堅持使用但馬高原放牧牛乳與在地天然酵母發酵，每日現烤的可頌外皮層次分明、生乳奶油菠蘿麵包酥脆溫潤，是溫泉街居民的心底秘密口袋名單，保證絕非連鎖品牌！",
        address = "兵庫県豊岡市城崎町湯島388",
        phone = "0796-32-3324",
        alternativeNote = "💡 備案提醒：若當日可頌或菠蘿手作限量完售，推薦改至附近的『Haku』文青咖啡館或去『圓山菓寮』購買酥皮年輪蛋糕，同樣能品嚐到城崎當地濃郁的小樣乳香！"
    ),
    ExploreSpot(
        category = "小吃",
        region = "鳥取/砂丘",
        name = "鳥取 龜井堂櫻花本店",
        jpName = "亀井堂 (サンドパン)",
        desc = "創立於昭和23年（1948年），全鳥取無人不知、無人不曉的超傳奇地元烘焙老牌！以極其懷舊復古的藍色包裝紙著稱，其最經典的靈魂看板明星『Sand Bread (夾心沙拉麵包)』內夾特調微甜花生奶油，質地極度柔軟多汁，代表了鳥取一整代人七十餘年的童年味道，純自營、無分店！",
        address = "鳥取県鳥取市栄町 (鳥取車站前 local 賣店及市區老牌本店均有專櫃販售)",
        phone = "0857-22-2100",
        alternativeNote = "💡 備案提醒：若在車站或本店太遲去已被當地熟客售磬，可去鳥取特販櫃碰碰運氣，或直接造訪鳥取在地的溫情老夫妻手作烘焙坊『Boulangerie Le Petit Souire』，其天然發酵起司歐式麵包同樣富有層次。"
    ),
    ExploreSpot(
        category = "食物",
        region = "松江/出雲",
        name = "秋鹿町森林小屋 Panya",
        jpName = "パン屋の小屋 (Panya-san no Koya)",
        desc = "座落在松江近郊森林山丘上的全手工木構烘焙屋。由懷抱匠人精神的職人一手打理，採用島根縣嚴選的夢幻國產麥粉與自家黑麥天然酵母，出爐的法式鄉村硬發酵麵包與松露鹽可頌芳香撲鼻、扎實彈牙，是松江一帶饕客願意千里驅車朝聖的精緻世外桃源麵包屋，保證完全獨立自營！",
        address = "島根県松江市秋鹿町3255",
        phone = "0852-88-2121",
        alternativeNote = "💡 備案提醒：因一週僅營業特定數天且在隱密山林。若交通或營業日不便，推薦直接改往松江市區老街神門通的百年老牌『Boulangerie Moritani (森谷商店麵包)』，品嚐流傳一甲子的地元紅豆牛奶麵包！"
    ),
    ExploreSpot(
        category = "食物",
        region = "岡山/神戶",
        name = "倉敷白壁石窯 Mugi",
        jpName = "ブーランジェリー ムギ (Boulangerie mugi)",
        desc = "坐落於倉敷美觀地區、以江戶時代古老白壁町家遺產改造的經典法國風老鋪麵包坊！兩層樓充滿濃郁天然麥香，1F是櫃檯與石窯，2F是復古木桌座區。採用法國進口石磨麵粉與純手工天然酵母，放在重型石窯中高溫高濕烘烤，窯烤脆皮可頌與酒漬無花果黑麥麵包，層次深邃，是全日本老饕到訪倉敷必朝聖的非連鎖神級烘焙店！",
        address = "岡山県倉敷市阿知2-25-40",
        phone = "086-427-4649",
        alternativeNote = "💡 備案提醒：週末因購買人潮多，建議早上10點前到訪。若遇例休，可在斜對面的町屋遺產改建老店『三宅商店』或『常春藤廣場』，品嚐著名的當季限定大納言白桃聖代與現烤厚鬆餅，享受完全相同的愜意時光。"
    ),
    ExploreSpot(
        category = "食物",
        region = "鳥取/砂丘",
        name = "漁夫直送 むらかみ水產",
        jpName = "むらかみ水産 (鳥取駅前店)",
        desc = "拒絕連鎖的鳥取在地第一代海鮮大排檔割烹。由當地實力雄厚的資深漁夫家族一手直營，每日晨間將賀露港新鮮捕撈的幻之「猛者蝦」、地產紅楚蟹及特大甘鯛直接原車運送。招牌海鮮蓋飯豪邁度全網第一，螃蟹味噌大湯更是用上整隻鮮蟹，純樸美味且極具海港生活感，深受在地居民愛戴！",
        address = "鳥取県鳥取市永楽温泉町351",
        phone = "0857-22-2255",
        alternativeNote = "💡 備案提醒：若遇例行休市，強烈建議改往步行5分鐘的鳥取民藝名鋪『たくみ割烹店』品嚐元祖牛骨高湯和牛極致刷刷鍋；或者開車前往萬年不敗的賀露魚市場『賀露幸』海鮮食堂。"
    ),
    ExploreSpot(
        category = "食物",
        region = "松江/出雲",
        name = "湖畔木屋 梢庵",
        jpName = "珈琲館 梢庵 (しょうあん)",
        desc = "座落在宍道湖畔、完全獨立自營的絕景手工木屋烘焙咖啡館。每日限量提供職人手烤鮮奶吐司與焦糖奶油司康。坐在美麗的湖景觀景窗邊，一邊啃著滿溢麥香的手作點心，一邊飽覽宍道湖波光粼粼的絕美夕陽，是松江市民私藏多年的療癒聖地，絕非連鎖品牌！",
        address = "島根県松江市秋鹿町329-10",
        phone = "0852-88-3535",
        alternativeNote = "💡 備案提醒：若傍晚造訪遇到手作麵包甜品售完，推薦改往附近的『湖北咖啡館』，在同樣面湖的復古露台享用香濃起司夾心鬆餅與自家烘焙純黑咖啡。"
    ),
    ExploreSpot(
        category = "食物",
        region = "境港/米子",
        name = "Le Pandemonium 烘焙坊",
        jpName = "パン屋 ル・パンデモニウム",
        desc = "米子市區人氣爆棚的純自營「復古歐風手作烘焙坊」。堅持零化學添加、純小麥粉與當地熟成水果天然酵母慢速發酵。招牌手作『米子大蔥培根法棍』與『濃厚開心果生乳圓包』外皮酥脆香濃、內餡彈牙多汁，開店一小時即被當地熟客橫掃一空，是絕對不容錯過的米子手工傳奇！",
        address = "鳥取県米子市西町90",
        phone = "0859-32-1134",
        alternativeNote = "💡 備案提醒：若早晨太遲造訪無奈售罄，推薦去米子站周邊的『一刻堂』傳統手作大福鋪，品嚐爆漿的時令黑芝麻草莓大福，亦可步行至附近的文青咖啡館咖啡休憩。"
    ),
    ExploreSpot(
        category = "食物",
        region = "城崎/但馬",
        name = "地藏湯前 いなば鮮魚",
        jpName = "いなば鮮魚 (Inaba Sengyo)",
        desc = "由老字號名牌鮮魚鋪直接開辦、僅此一家的港口直送自營割烹食堂。老掌櫃親自在清晨從津居山港採購最優質的野生松葉蟹、猛者蝦與極鮮青甘魚。一碗豪邁的『漁夫熟成海鮮丼』配上特製鰹魚醬油與熱騰騰的現煮特大螃蟹味噌大骨湯，鮮甜滋味在舌尖綻放，是在地老饕極力推崇的清單！",
        address = "兵庫県豊岡市城崎町湯島224",
        phone = "0796-32-2253",
        alternativeNote = "💡 備案提醒：如遇季節性港口休市，推薦步行2分鐘改往溫泉街旁的『魚居 (Uoi)』海鮮食堂，品嚐原汁原味的鹽烤津居山港地鮮真鯛，同樣肥美且極具在地特色！"
    ),
    ExploreSpot(
        category = "景點",
        region = "岡山/神戶",
        name = "驚安殿堂 唐吉訶德 三宮店",
        jpName = "MEGAドン・キホーテ 神戸三宮店",
        desc = "座落在神戶三宮中心地帶、全天候24小時營業的超大型免稅驚安殿堂旗艦店！多層樓購物空間包攬全日本最齊全的伴手禮、人氣彩妝、母嬰藥妝、潮流零食及奇特小物。提供現場即時免稅退稅，是遊客歸國前最後衝刺與深夜掃貨的首選勝地！",
        address = "兵庫県神戸市中央区下山手通2-11-5",
        phone = "078-335-1811",
        website = "https://www.donki.com",
        alternativeNote = "💡 購物小撇步：建議提前下載並出示電子免稅優惠券，可額外獲得 5% 優惠！若三宮店人流排隊過長，步行 10 分鐘內的神戶元町店或周邊精緻藥妝鋪同樣是深夜補貨的好去處。"
    )
)

@Composable
fun ExploreTabContent(
    onCopy: (String, String) -> Unit,
    onSpeak: (String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("全部") }
    var selectedRegion by remember { mutableStateOf("全部") }

    val categories = listOf("全部", "景點", "園區", "食物", "小吃")
    val regions = listOf("全部", "城崎/但馬", "鳥取/砂丘", "境港/米子", "松江/出雲")

    val filteredSpots = remember(searchQuery, selectedCategory, selectedRegion) {
        ExploreSpots.filter { spot ->
            val matchesCategory = selectedCategory == "全部" || spot.category == selectedCategory
            val matchesRegion = selectedRegion == "全部" || spot.region == selectedRegion
            val matchesSearch = searchQuery.isEmpty() ||
                spot.name.contains(searchQuery, ignoreCase = true) ||
                spot.jpName.contains(searchQuery, ignoreCase = true) ||
                spot.desc.contains(searchQuery, ignoreCase = true) ||
                spot.alternativeNote.contains(searchQuery, ignoreCase = true) ||
                spot.region.contains(searchQuery, ignoreCase = true) ||
                spot.category.contains(searchQuery, ignoreCase = true)

            matchesCategory && matchesRegion && matchesSearch
        }
    }

    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 8.dp)
    ) {
        // Search bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
                .testTag("explore_search_input"),
            placeholder = { Text("搜尋景點/園區/美食/備案關鍵字...", color = TravelTheme.TextSecondary, fontSize = 13.sp) },
            leadingIcon = { Text("🔍", fontSize = 18.sp, modifier = Modifier.padding(start = 8.dp)) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Text("✕", color = Color.White)
                    }
                }
            },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = TravelTheme.AccentBlue,
                unfocusedBorderColor = TravelTheme.OutlineColor,
                focusedContainerColor = TravelTheme.CardBg.copy(alpha = 0.5f),
                unfocusedContainerColor = TravelTheme.CardBg.copy(alpha = 0.5f)
            ),
            shape = RoundedCornerShape(12.dp)
        )

        // Category Selection Row
        Text(
            text = "📁 分類篩選",
            color = TravelTheme.AccentBlue,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(bottom = 12.dp)
        ) {
            items(categories) { cat ->
                val isSelected = selectedCategory == cat
                Surface(
                    onClick = { selectedCategory = cat },
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) TravelTheme.AccentBlue else TravelTheme.CardBg,
                    border = BorderStroke(1.dp, if (isSelected) TravelTheme.AccentBlue else TravelTheme.OutlineColor),
                    modifier = Modifier.testTag("category_chip_$cat")
                ) {
                    Text(
                        text = cat,
                        color = if (isSelected) Color(0xFF002F64) else TravelTheme.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Region Selection Row
        Text(
            text = "📍 地區篩選",
            color = TravelTheme.AccentBlue,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(bottom = 16.dp)
        ) {
            items(regions) { reg ->
                val isSelected = selectedRegion == reg
                Surface(
                    onClick = { selectedRegion = reg },
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) TravelTheme.AccentBlue else TravelTheme.CardBg,
                    border = BorderStroke(1.dp, if (isSelected) TravelTheme.AccentBlue else TravelTheme.OutlineColor),
                    modifier = Modifier.testTag("region_chip_$reg")
                ) {
                    Text(
                        text = reg,
                        color = if (isSelected) Color(0xFF002F64) else TravelTheme.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Search count & list
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "💡 共篩選出 ${filteredSpots.size} 個備案與熱門資料",
                color = TravelTheme.TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            if (searchQuery.isNotEmpty() || selectedCategory != "全部" || selectedRegion != "全部") {
                Text(
                    text = "重置篩選",
                    color = TravelTheme.AccentBlue,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable {
                        searchQuery = ""
                        selectedCategory = "全部"
                        selectedRegion = "全部"
                    }
                )
            }
        }

        if (filteredSpots.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(TravelTheme.CardBg.copy(alpha = 0.3f))
                    .border(1.dp, TravelTheme.CardBorder, RoundedCornerShape(12.dp))
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🔍", fontSize = 32.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("未找到相符的景點/美食備案資料", color = TravelTheme.TextSecondary, fontSize = 13.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("請更換篩選條件或輸入不同關鍵字", color = TravelTheme.TextSecondary.copy(alpha = 0.6f), fontSize = 11.sp)
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filteredSpots) { spot ->
                    // Determine category tag color
                    val tagColor = when (spot.category) {
                        "景點" -> Color(0xFF0D47A1) // Deep Blue
                        "園區" -> Color(0xFF1B5E20) // Deep Green
                        "食物" -> Color(0xFFB71C1C) // Deep Red
                        "小吃" -> Color(0xFFE65100) // Deep Orange
                        else -> TravelTheme.AccentBlue
                    }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, TravelTheme.CardBorder, RoundedCornerShape(12.dp))
                            .clickable {
                                try {
                                    val query = "${spot.name} ${spot.address}"
                                    val geoUri = "geo:0,0?q=${Uri.encode(query)}"
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(geoUri)).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    })
                                } catch (e: Exception) {
                                    try {
                                        val query = "${spot.name} ${spot.address}"
                                        val webMapsUri = "https://www.google.com/maps/search/?api=1&query=${Uri.encode(query)}"
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webMapsUri)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        })
                                    } catch (ex: Exception) {
                                        onCopy(spot.address, "已複製地址：${spot.address}")
                                    }
                                }
                            },
                        colors = CardDefaults.cardColors(containerColor = TravelTheme.CardBg),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp)
                        ) {
                            // Category Tags & Region Header
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    // Category Tag
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = tagColor
                                    ) {
                                        Text(
                                            text = spot.category,
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Black,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    // Region Tag
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = TravelTheme.OutlineColor
                                    ) {
                                        Text(
                                            text = spot.region,
                                            color = TravelTheme.TextSecondary,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // Name & Speak/Copy UI
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = spot.name,
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = spot.jpName,
                                        color = TravelTheme.AccentBlue,
                                        fontSize = 12.sp,
                                        fontStyle = FontStyle.Italic,
                                        fontFamily = FontFamily.SansSerif
                                    )
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    IconButton(
                                        onClick = { onSpeak(spot.jpName) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Text("🔊", fontSize = 16.sp)
                                    }
                                    IconButton(
                                        onClick = { onCopy(spot.jpName, "日文名稱") },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        CustomCopyIcon(color = TravelTheme.AccentBlue)
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // Short Desc
                            Text(
                                text = spot.desc,
                                color = TravelTheme.TextSecondary,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            // Highlighted B-plan (AlternativeNote) - Extremely vital for user's requested scenario!
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(TravelTheme.EmergencyAccent.copy(alpha = 0.08f))
                                    .border(1.dp, TravelTheme.EmergencyAccent.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = spot.alternativeNote,
                                    color = TravelTheme.AccentOrange,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    lineHeight = 15.sp
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            // Quick Actions Block (Maps, Tel, Web, WebSearch)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Button(
                                    onClick = {
                                        val geoUri = "geo:0,0?q=${Uri.encode(spot.name + " " + spot.address)}"
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(geoUri)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        try {
                                            context.startActivity(intent)
                                        } catch (e: Exception) {
                                            try {
                                                // Fallback browser maps link
                                                val webMapsUri = "https://www.google.com/maps/search/?api=1&query=${Uri.encode(spot.name + " " + spot.address)}"
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webMapsUri)).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                })
                                            } catch (ex: Exception) {
                                                // Fallback to clipboard
                                                onCopy(spot.address, "已複製地址：${spot.address}")
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f).height(34.dp),
                                    contentPadding = PaddingValues(0.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = TravelTheme.OutlineColor),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text("📍 地圖", color = TravelTheme.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }

                                if (spot.phone.isNotEmpty()) {
                                    Button(
                                        onClick = {
                                            try {
                                                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${spot.phone}")).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                context.startActivity(intent)
                                            } catch (e: Exception) {
                                                onCopy(spot.phone, "已複製電話：${spot.phone}")
                                            }
                                        },
                                        modifier = Modifier.weight(1f).height(34.dp),
                                        contentPadding = PaddingValues(0.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = TravelTheme.OutlineColor),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text("📞 電話", color = TravelTheme.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                if (spot.website.isNotEmpty()) {
                                    Button(
                                        onClick = {
                                            try {
                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(spot.website)).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                context.startActivity(intent)
                                            } catch (e: Exception) {
                                                onCopy(spot.website, "已複製官網網址")
                                            }
                                        },
                                        modifier = Modifier.weight(1f).height(34.dp),
                                        contentPadding = PaddingValues(0.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = TravelTheme.OutlineColor),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text("🌐 官網", color = TravelTheme.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                Button(
                                    onClick = {
                                        try {
                                            val searchUrl = "https://www.google.com/search?q=${Uri.encode("鳥取 城崎 " + spot.name)}"
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(searchUrl)).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            })
                                        } catch (e: Exception) {
                                            onCopy(spot.name, "已複製店名：${spot.name}")
                                        }
                                    },
                                    modifier = Modifier.weight(1f).height(34.dp),
                                    contentPadding = PaddingValues(0.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = TravelTheme.AccentBlue.copy(alpha = 0.2f)),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text("🔍 搜尋", color = TravelTheme.AccentBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}