package com.athletebridge.android.ui.places

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.athletebridge.android.data.model.SignupEvent
import com.athletebridge.android.data.repository.PlaceRepository
import com.google.firebase.auth.FirebaseAuth
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*
import javax.inject.Inject
import com.athletebridge.android.ui.theme.LogoGreen
import com.athletebridge.android.ui.theme.StatusCancelled

data class SignupEventDetailUiState(
    val isLoading: Boolean = false,
    val event: SignupEvent? = null,
    val placeId: String = "",
    val isUpdating: Boolean = false,
    val error: String? = null,
    val info: String? = null,
    // Sign-up history; only organizers can read it, so it stays empty for players
    val history: List<com.athletebridge.android.data.model.SignupHistoryEntry> = emptyList()
)

@HiltViewModel
class SignupEventDetailViewModel @Inject constructor(
    private val placeRepo: PlaceRepository,
    private val clientRepo: com.athletebridge.android.data.repository.ClientRepository,
    private val coachRepo: com.athletebridge.android.data.repository.CoachRepository,
    private val auth: FirebaseAuth
) : ViewModel() {

    private val _uiState = MutableStateFlow(SignupEventDetailUiState())
    val uiState: StateFlow<SignupEventDetailUiState> = _uiState

    val currentUserId: String get() = auth.currentUser?.uid ?: ""

    private suspend fun currentUserName(): String =
        clientRepo.fetchClient(currentUserId)?.name?.takeIf { it.isNotBlank() }
            ?: coachRepo.fetchCoach(currentUserId)?.name?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.displayName ?: "Unknown"

    private var observeJob: Job? = null
    private var historyJob: Job? = null

    /** Follows the event live, so sign-ups from the web or other phones show up without reopening the screen. */
    fun load(placeId: String, eventId: String) {
        if (observeJob != null && _uiState.value.placeId == placeId && _uiState.value.event?.id == eventId) return
        observeJob?.cancel()
        _uiState.update { it.copy(isLoading = true, placeId = placeId) }
        observeJob = viewModelScope.launch {
            placeRepo.observeEvent(eventId)
                .catch { e -> _uiState.update { it.copy(isLoading = false, error = e.message) } }
                .collect { event -> _uiState.update { it.copy(isLoading = false, event = event) } }
        }
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            placeRepo.observeHistory(eventId)
                .catch { /* not an organizer of this event: no history */ }
                .collect { entries -> _uiState.update { it.copy(history = entries) } }
        }
    }

    /** Runs a change; the live listener brings the updated event back. */
    private fun act(block: suspend (eventId: String) -> Result<*>) {
        val eventId = _uiState.value.event?.id ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdating = true, error = null) }
            val result = block(eventId)
            _uiState.update { it.copy(isUpdating = false, error = result.exceptionOrNull()?.message) }
        }
    }

    fun register() = act { id ->
        placeRepo.registerForEvent(id, currentUserId, currentUserName(), auth.currentUser?.email ?: "")
    }

    fun unregister() = act { id -> placeRepo.unregisterFromEvent(id, currentUserId) }

    fun joinWaitlist() = act { id ->
        placeRepo.joinWaitlist(id, currentUserId, currentUserName(), auth.currentUser?.email ?: "")
    }

    fun leaveWaitlist() = act { id -> placeRepo.leaveWaitlist(id, currentUserId) }

    /** Player marks their own signup as paid — pending organizer confirmation. */
    fun selfReportPaid() = act { id -> placeRepo.selfReportPaid(id, currentUserId) }

    /** Organizer setting: whether players may mark themselves paid. */
    fun setAllowSelfReport(allowed: Boolean) = act { id -> placeRepo.setAllowSelfReport(id, allowed) }

    /** Creator: toggle whether an attendee has paid the event fee. */
    fun togglePaid(signupId: String, paid: Boolean) = act { id -> placeRepo.toggleSignupPaid(id, signupId, paid) }

    /** Creator: roll a weekly event forward one week with a fresh signup list. */
    fun scheduleNextWeek() {
        val event = _uiState.value.event ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdating = true) }
            val result = placeRepo.createNextOccurrence(event)
            _uiState.update {
                it.copy(
                    isUpdating = false,
                    error = result.exceptionOrNull()?.message
                        ?: if (result.isSuccess) null else it.error,
                    info = if (result.isSuccess) "Next week's event created" else null
                )
            }
        }
    }

    fun clearInfo() {
        _uiState.update { it.copy(info = null) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignupEventDetailScreen(
    placeId: String,
    eventId: String,
    onBack: () -> Unit,
    viewModel: SignupEventDetailViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()

    LaunchedEffect(placeId, eventId) { viewModel.load(placeId, eventId) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Event Details") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    // Share the public sign-up link (works without the app), as on iOS and the web admin
                    uiState.event?.let { event -> ShareEventMenu(event) }
                }
            )
        }
    ) { padding ->
        if (uiState.isLoading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            val event = uiState.event
            if (event == null) {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Text("Event not found")
                }
            } else {
                val uid = viewModel.currentUserId
                val isRegistered = event.isRegistered(uid)

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        // Long attendee lists (and the organizer buttons below them) must be reachable
                        .verticalScroll(androidx.compose.foundation.rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(event.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

                            event.eventDate?.let { date ->
                                Text(
                                    SimpleDateFormat("EEEE, MMM d, yyyy 'at' h:mm a", Locale.getDefault()).format(date),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            event.description?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodyMedium)
                            }

                            if (event.maxSignups > 0) {
                                HorizontalDivider()
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Capacity", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("${event.signupCount} / ${event.maxSignups}")
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Spots Remaining", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        if (event.isFull) "Full" else "${event.spotsRemaining}",
                                        color = if (event.isFull) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            event.feeUSD?.takeIf { it > 0 }?.let { fee ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Fee", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(String.format(Locale.US, "$%.2f per player", fee))
                                }
                            }
                            event.signupOpensAt?.takeIf { !event.isSignupOpen() }?.let { opens ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Sign-ups open", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(SimpleDateFormat("EEE, MMM d 'at' h:mm a", Locale.getDefault()).format(opens))
                                }
                            }
                            if (event.isRecurringWeekly) {
                                Text(
                                    "Repeats weekly",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    uiState.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    uiState.info?.let {
                        Text(it, color = LogoGreen)
                        LaunchedEffect(it) {
                            kotlinx.coroutines.delay(3000)
                            viewModel.clearInfo()
                        }
                    }

                    // Fee payment — shown to attendees when the event charges a fee
                    val isCreator = event.createdBy == uid
                    val fee = event.feeUSD?.takeIf { it > 0 }
                    if (fee != null && !isCreator && isRegistered) {
                        val mySignup = event.signups.firstOrNull { it.userId == uid }
                        when {
                            mySignup?.paid == true ->
                                Text("You're marked as paid ✓", color = LogoGreen, fontWeight = FontWeight.SemiBold)

                            mySignup?.selfPaid == true ->
                                Text(
                                    "Payment reported — awaiting organizer confirmation",
                                    color = MaterialTheme.colorScheme.tertiary,
                                    fontWeight = FontWeight.SemiBold
                                )

                            else -> {
                                val payUrl = event.resolvedPaymentURL
                                if (payUrl != null) {
                                    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                                    OutlinedButton(
                                        onClick = { uriHandler.openUri(payUrl) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text(String.format(Locale.US, "Pay $%.2f", fee)) }
                                } else {
                                    Text(
                                        String.format(Locale.US, "Bring $%.2f to the event", fee),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (event.allowSelfReportPaid) {
                                    TextButton(
                                        onClick = { viewModel.selfReportPaid() },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("I've Paid") }
                                }
                            }
                        }
                    }

                    // Organizer payment settings
                    if (isCreator && fee != null) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Players can mark themselves paid")
                            Switch(
                                checked = event.allowSelfReportPaid,
                                onCheckedChange = { viewModel.setAllowSelfReport(it) }
                            )
                        }
                    }

                    // Creator: attendee list with paid checkmarks + weekly rollover
                    if (isCreator && event.signups.isNotEmpty()) {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val reported = event.selfReportedCount
                                Text(
                                    if (fee != null)
                                        "Signed Up (${event.signups.size}) · ${event.paidCount} paid" +
                                            (if (reported > 0) " · $reported reported" else "")
                                    else "Signed Up (${event.signups.size})",
                                    fontWeight = FontWeight.SemiBold
                                )
                                event.signups.forEach { signup ->
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column {
                                            Text(signup.name)
                                            Text(
                                                signup.email,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (fee != null && signup.selfPaid && !signup.paid) {
                                                Text(
                                                    "Reported paid — tap to confirm",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.tertiary
                                                )
                                            }
                                        }
                                        if (fee != null) {
                                            Checkbox(
                                                checked = signup.paid,
                                                onCheckedChange = { viewModel.togglePaid(signup.id, it) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    // Organizer: everything that happened to the list, including who withdrew
                    if (isCreator && uiState.history.isNotEmpty()) {
                        SignupActivityCard(uiState.history)
                    }

                    if (isCreator && event.isRecurringWeekly) {
                        OutlinedButton(
                            onClick = { viewModel.scheduleNextWeek() },
                            enabled = !uiState.isUpdating,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Schedule Next Week's Event") }
                    }

                    val isWaitlisted = event.isWaitlisted(uid)
                    when {
                        isRegistered -> Button(
                            onClick = { viewModel.unregister() },
                            enabled = !uiState.isUpdating,
                            colors = ButtonDefaults.buttonColors(containerColor = StatusCancelled),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Unregister") }

                        isWaitlisted -> {
                            val position = event.waitlistPosition(uid)
                            Text(
                                "You're #${position ?: "?"} on the waitlist — we'll notify you when a spot opens up.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = { viewModel.leaveWaitlist() },
                                enabled = !uiState.isUpdating,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Leave Waitlist") }
                        }

                        // Locked until the organizer's opening time (the server and rules enforce it too)
                        !isCreator && !event.isSignupOpen() -> {
                            val opens = event.signupOpensAt
                            Text(
                                if (opens != null) "Sign-ups open " + SimpleDateFormat("EEEE, MMM d 'at' h:mm a", Locale.getDefault()).format(opens)
                                else "Sign-ups aren't open yet",
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }

                        event.isFull -> {
                            if (event.waitlist.isNotEmpty()) {
                                Text(
                                    "${event.waitlist.size} ${if (event.waitlist.size == 1) "person is" else "people are"} on the waitlist.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(
                                onClick = { viewModel.joinWaitlist() },
                                enabled = !uiState.isUpdating,
                                colors = ButtonDefaults.buttonColors(containerColor = LogoGreen),
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Event Full — Join Waitlist") }
                        }

                        else -> Button(
                            onClick = { viewModel.register() },
                            enabled = !uiState.isUpdating,
                            colors = ButtonDefaults.buttonColors(containerColor = LogoGreen),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Register") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SignupActivityCard(history: List<com.athletebridge.android.data.model.SignupHistoryEntry>) {
    var showAll by remember { mutableStateOf(false) }
    val shown = if (showAll) history else history.take(8)
    val withdrew = history.count { it.isWithdrawal }
    val timeFmt = remember { SimpleDateFormat("EEE MMM d, h:mm a", Locale.getDefault()) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Activity" + if (withdrew > 0) " · $withdrew withdrew" else "",
                fontWeight = FontWeight.SemiBold
            )
            shown.forEach { entry ->
                Column {
                    Text(
                        entry.text,
                        color = if (entry.isWithdrawal || entry.type == "removed") StatusCancelled else MaterialTheme.colorScheme.onSurface
                    )
                    entry.at?.let {
                        Text(timeFmt.format(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (history.size > shown.size || showAll) {
                TextButton(onClick = { showAll = !showAll }) {
                    Text(if (showAll) "Show less" else "Show all (${history.size})")
                }
            }
        }
    }
}

/** Share sheet text for an event: title, date, spots left and the public sign-up link. */
internal fun shareEventText(event: SignupEvent): String = buildString {
    append(event.title)
    event.eventDate?.let { append(" · ").append(SimpleDateFormat("EEE, MMM d 'at' h:mm a", Locale.US).format(it)) }
    if (event.placeName.isNotBlank()) append("\n").append(event.placeName)
    event.feeUSD?.takeIf { it > 0 }?.let { append("\n").append(String.format(Locale.US, "$%.2f per player", it)) }
    if (event.maxSignups > 0) {
        val left = (event.maxSignups - event.signupCount).coerceAtLeast(0)
        append("\n").append(if (left == 0) "Full — join the waitlist in the app" else "$left of ${event.maxSignups} spots left")
    }
    append("\nSign up: ").append(event.shareURL)
}

/** Post text for Facebook: the share text without the link (Facebook attaches the link as a preview card). */
internal fun facebookPostText(event: SignupEvent): String =
    shareEventText(event).lines().filterNot { it.startsWith("Sign up: ") }.joinToString("\n")

/** Facebook's share dialog with the event's sign-up link attached (timeline, a page or a group). */
internal fun facebookShareUrl(event: SignupEvent): String =
    "https://www.facebook.com/sharer/sharer.php?u=" + java.net.URLEncoder.encode(event.shareURL, "UTF-8")

/**
 * Share menu: Facebook (Facebook won't prefill a post, so the text is copied to paste in, then its share
 * dialog opens with the link and the event's preview), the phone's share sheet, or copy the link.
 */
@Composable
private fun ShareEventMenu(event: SignupEvent) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var open by remember { mutableStateOf(false) }
    fun copy(label: String, text: String) {
        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
    }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.Share, contentDescription = "Share sign-up link")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Share on Facebook") },
                onClick = {
                    open = false
                    copy("Post text", facebookPostText(event))
                    android.widget.Toast.makeText(context, "Post text copied — paste it into your Facebook post", android.widget.Toast.LENGTH_LONG).show()
                    try {
                        androidx.browser.customtabs.CustomTabsIntent.Builder().build()
                            .launchUrl(context, android.net.Uri.parse(facebookShareUrl(event)))
                    } catch (e: android.content.ActivityNotFoundException) {
                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(facebookShareUrl(event))))
                    }
                }
            )
            DropdownMenuItem(
                text = { Text("Share…") },
                onClick = { open = false; context.startActivity(shareEventIntent(event)) }
            )
            DropdownMenuItem(
                text = { Text("Copy link") },
                onClick = {
                    open = false
                    copy("Sign-up link", event.shareURL)
                    android.widget.Toast.makeText(context, "Link copied", android.widget.Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}

private fun shareEventIntent(event: SignupEvent): android.content.Intent =
    android.content.Intent.createChooser(
        android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, event.title)
            putExtra(android.content.Intent.EXTRA_TEXT, shareEventText(event))
        },
        "Share sign-up link"
    )
