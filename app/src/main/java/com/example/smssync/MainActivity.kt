package com.example.smssync

import android.Manifest
import android.content.ContentResolver
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Telephony
import android.telephony.SmsManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SmsItem(
    val id: Long,
    val address: String,
    val body: String,
    val date: Long
)

private val BgDark = Color(0xFF0E1117)
private val SurfaceCard = Color(0xFF171C26)
private val SurfaceElevated = Color(0xFF1F2735)
private val GoldAccent = Color(0xFFB79A05)
private val GoldSoft = Color(0xFF87782A)
private val TextPrimary = Color(0xFFF3F5F8)
private val TextMuted = Color(0xFF9AA4B2)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = GoldAccent,
                    secondary = GoldSoft,
                    background = BgDark,
                    surface = SurfaceCard,
                    onPrimary = Color(0xFF141103),
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                PulseSyncSmsScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PulseSyncSmsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasReadSms by remember { mutableStateOf(checkPermission(context, Manifest.permission.READ_SMS)) }
    var hasSendSms by remember { mutableStateOf(checkPermission(context, Manifest.permission.SEND_SMS)) }
    var messages by remember { mutableStateOf<List<SmsItem>>(emptyList()) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var searchQuery by remember { mutableStateOf("") }
    var targetNumber by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("آماده برای بارگذاری پیامک‌ها") }
    var showSendDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasReadSms = result[Manifest.permission.READ_SMS] == true || checkPermission(context, Manifest.permission.READ_SMS)
        hasSendSms = result[Manifest.permission.SEND_SMS] == true || checkPermission(context, Manifest.permission.SEND_SMS)
        if (hasReadSms) {
            scope.launch {
                isLoading = true
                val res = loadInboxMessages(context.contentResolver)
                messages = res.first
                statusMessage = res.second
                isLoading = false
            }
        } else {
            statusMessage = "دسترسی READ_SMS داده نشد. از تنظیمات برنامه مجوز پیامک را فعال کنید."
        }
    }

    fun requestPermissionsAndLoad() {
        val perms = buildList {
            add(Manifest.permission.READ_SMS)
            add(Manifest.permission.RECEIVE_SMS)
            add(Manifest.permission.SEND_SMS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(perms)
    }

    LaunchedEffect(Unit) {
        hasReadSms = checkPermission(context, Manifest.permission.READ_SMS)
        hasSendSms = checkPermission(context, Manifest.permission.SEND_SMS)
        if (hasReadSms) {
            isLoading = true
            val res = loadInboxMessages(context.contentResolver)
            messages = res.first
            statusMessage = res.second
            isLoading = false
        } else {
            requestPermissionsAndLoad()
        }
    }

    val filteredMessages = remember(messages, searchQuery) {
        if (searchQuery.isBlank()) messages
        else messages.filter {
            it.address.contains(searchQuery, ignoreCase = true) ||
                it.body.contains(searchQuery, ignoreCase = true)
        }
    }

    Scaffold(
        containerColor = BgDark,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = SurfaceCard,
                    titleContentColor = TextPrimary
                ),
                title = {
                    Column {
                        Text(
                            text = "PulseSync",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            hasReadSms = checkPermission(context, Manifest.permission.READ_SMS)
                            if (!hasReadSms) {
                                requestPermissionsAndLoad()
                                return@launch
                            }
                            isLoading = true
                            val res = loadInboxMessages(context.contentResolver)
                            messages = res.first
                            statusMessage = res.second
                            isLoading = false
                        }
                    }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "نوسازی", tint = GoldAccent)
                    }
                    IconButton(onClick = {
                        val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                        context.startActivity(intent)
                    }) {
                        Icon(Icons.Outlined.Settings, contentDescription = "تنظیمات", tint = TextMuted)
                    }
                }
            )
        },
        bottomBar = {
            AnimatedVisibility(visible = selectedIds.isNotEmpty()) {
                Surface(
                    color = SurfaceElevated,
                    tonalElevation = 8.dp,
                    border = BorderStroke(1.dp, GoldSoft.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = " پیامک انتخاب شده",
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Text(
                                text = if (hasSendSms) "آماده ارسال" else "نیاز به مجوز SEND_SMS",
                                style = MaterialTheme.typography.labelSmall,
                                color = GoldAccent
                            )
                        }
                        Button(
                            onClick = { showSendDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GoldAccent,
                                contentColor = Color(0xFF141103)
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("ارسال انتخاب‌شده‌ها", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 14.dp)
        ) {
            Spacer(Modifier.height(10.dp))

            // نوار خلاصه وضعیت و انتخاب همه
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceCard,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.07f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                listOf(GoldSoft.copy(alpha = 0.22f), SurfaceCard)
                            )
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = if (hasReadSms) GoldAccent else Color(0xFFE57373),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (hasReadSms) "READ_SMS فعال ()" else "READ_SMS غیرفعال",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    if (filteredMessages.isNotEmpty()) {
                        val allSelected = filteredMessages.all { it.id in selectedIds }
                        TextButton(onClick = {
                            selectedIds = if (allSelected) emptySet()
                            else selectedIds + filteredMessages.map { it.id }
                        }) {
                            Text(
                                text = if (allSelected) "لغو انتخاب" else "انتخاب همه",
                                color = GoldAccent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                placeholder = { Text("جستجو در فرستنده یا متن پیامک...", color = TextMuted) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = TextMuted) }
            )

            Spacer(Modifier.height(10.dp))

            when {
                isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = GoldAccent)
                    }
                }
                !hasReadSms -> {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = SurfaceCard,
                        border = BorderStroke(1.dp, GoldSoft.copy(alpha = 0.4f))
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("مجوز خواندن پیامک فعال نیست", fontWeight = FontWeight.Bold)
                            Text(
                                "برای نمایش صندوق پیامک‌ها و تیک زدن آن‌ها، مجوز READ_SMS را بدهید.",
                                color = TextMuted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Button(
                                onClick = { requestPermissionsAndLoad() },
                                colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = Color.Black)
                            ) {
                                Text("درخواست مجوز")
                            }
                        }
                    }
                }
                filteredMessages.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(statusMessage, color = TextMuted)
                    }
                }
                else -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 90.dp)
                    ) {
                        items(filteredMessages, key = { it.id }) { item ->
                            val checked = item.id in selectedIds
                            SmsRowCard(
                                item = item,
                                checked = checked,
                                onToggle = {
                                    selectedIds = if (checked) selectedIds - item.id else selectedIds + item.id
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSendDialog) {
        AlertDialog(
            onDismissRequest = { showSendDialog = false },
            containerColor = SurfaceElevated,
            title = { Text("ارسال پیامک‌های انتخاب‌شده", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(" پیامک انتخاب شده است. شماره مقصد را وارد کنید:", color = TextMuted)
                    OutlinedTextField(
                        value = targetNumber,
                        onValueChange = { targetNumber = it },
                        singleLine = true,
                        label = { Text("شماره مقصد") }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val chosen = messages.filter { it.id in selectedIds }
                        showSendDialog = false
                        scope.launch {
                            val sentCount = sendSelectedSms(context, targetNumber.trim(), chosen)
                            Toast.makeText(context, " پیامک ارسال شد", Toast.LENGTH_SHORT).show()
                            selectedIds = emptySet()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = Color.Black)
                ) {
                    Text("ارسال")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSendDialog = false }) {
                    Text("انصراف", color = TextMuted)
                }
            }
        )
    }
}

@Composable
private fun SmsRowCard(
    item: SmsItem,
    checked: Boolean,
    onToggle: () -> Unit
) {
    val formatter = remember { SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onToggle),
        shape = RoundedCornerShape(16.dp),
        color = if (checked) SurfaceElevated else SurfaceCard,
        border = BorderStroke(
            width = 1.dp,
            color = if (checked) GoldAccent else Color.White.copy(alpha = 0.06f)
        )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = { onToggle() },
                colors = CheckboxDefaults.colors(
                    checkedColor = GoldAccent,
                    uncheckedColor = TextMuted,
                    checkmarkColor = Color(0xFF141103)
                )
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(GoldSoft.copy(alpha = 0.35f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = item.address.take(1).uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = GoldAccent,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = item.address.ifBlank { "ناشناس" },
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = formatter.format(Date(item.date)),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = item.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary.copy(alpha = 0.92f),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun checkPermission(context: android.content.Context, perm: String): Boolean =
    ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED

private suspend fun loadInboxMessages(resolver: ContentResolver): Pair<List<SmsItem>, String> =
    withContext(Dispatchers.IO) {
        val list = mutableListOf<SmsItem>()
        try {
            val uri = Telephony.Sms.Inbox.CONTENT_URI
            val projection = arrayOf(
                Telephony.Sms._ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE
            )
            resolver.query(uri, projection, null, null, " DESC")?.use { cursor ->
                val idIdx = cursor.getColumnIndex(Telephony.Sms._ID)
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                while (cursor.moveToNext()) {
                    list.add(
                        SmsItem(
                            id = if (idIdx >= 0) cursor.getLong(idIdx) else 0L,
                            address = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty() else "",
                            body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else "",
                            date = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                        )
                    )
                }
            }
            list to " پیامک بارگذاری شد"
        } catch (e: SecurityException) {
            emptyList<SmsItem>() to "خطای دسترسی READ_SMS: "
        } catch (e: Exception) {
            emptyList<SmsItem>() to "خطا در خواندن پیامک‌ها: "
        }
    }

private suspend fun sendSelectedSms(
    context: android.content.Context,
    destination: String,
    items: List<SmsItem>
): Int = withContext(Dispatchers.IO) {
    if (destination.isBlank() || items.isEmpty()) return@withContext 0
    val smsManager = context.getSystemService(SmsManager::class.java) ?: return@withContext 0
    var sent = 0
    for (msg in items) {
        try {
            val text = "[] ".take(1000)
            val parts = smsManager.divideMessage(text)
            smsManager.sendMultipartTextMessage(destination, null, parts, null, null)
            sent++
        } catch (_: Exception) {
        }
    }
    sent
}
