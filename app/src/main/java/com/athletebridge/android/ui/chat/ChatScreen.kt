package com.athletebridge.android.ui.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.athletebridge.android.data.model.ReportTarget
import com.athletebridge.android.data.model.ReportedContentType
import com.athletebridge.android.ui.safety.BlockedNotice
import com.athletebridge.android.ui.safety.SafetyDialogs
import com.athletebridge.android.ui.safety.SafetyMenu
import com.athletebridge.android.ui.safety.SafetyViewModel
import com.athletebridge.android.ui.safety.rememberSafetyDialogState
import com.athletebridge.android.ui.theme.LogoBlue
import com.athletebridge.android.ui.theme.LogoGreen
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    chatId: String,
    onBack: () -> Unit = {},
    viewModel: ChatViewModel = hiltViewModel(),
    safetyViewModel: SafetyViewModel = hiltViewModel()
) {
    val uiState by viewModel.chatScreenState.collectAsState()
    var messageText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val currentUid = viewModel.currentUid ?: ""
    val context = LocalContext.current
    val dialogs = rememberSafetyDialogState()
    val otherUid = uiState.otherUserId
    val otherName = uiState.otherUserName.ifBlank { "this user" }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            context.contentResolver.openInputStream(it)?.use { stream ->
                viewModel.sendImage(chatId, stream.readBytes())
            }
        }
    }

    LaunchedEffect(chatId) {
        viewModel.observeChat(chatId)
    }

    // Clear our typing state when leaving the chat
    DisposableEffect(chatId) {
        onDispose { viewModel.stopTyping(chatId) }
    }

    // Auto-scroll to bottom when new messages arrive or typing indicator appears
    LaunchedEffect(uiState.messages.size, uiState.showTyping) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.size - if (uiState.showTyping) 0 else 1)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(uiState.otherUserName.ifBlank { "Chat" }) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (otherUid.isNotEmpty()) {
                        SafetyMenu(
                            reportLabel = "Report $otherName",
                            onReport = {
                                // Their latest messages give the team context, even if they're later blocked
                                val recent = uiState.messages.filter { it.senderId == otherUid }.takeLast(5)
                                    .joinToString("\n") { it.text.ifBlank { it.imageURL?.let { url -> "[photo] $url" }.orEmpty() } }
                                dialogs.report(
                                    ReportTarget(
                                        type = ReportedContentType.USER,
                                        reportedUserId = otherUid,
                                        reportedUserName = uiState.otherUserName,
                                        contentPath = "chats/$chatId",
                                        contentText = recent
                                    )
                                )
                            },
                            blockName = otherName,
                            isBlocked = uiState.blockedByMe,
                            onBlock = { dialogs.confirmBlock(otherUid, otherName) },
                            onUnblock = { safetyViewModel.unblock(otherUid, otherName) }
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (!uiState.canSend) {
                Surface(tonalElevation = 3.dp) {
                    if (uiState.blockedByMe) {
                        BlockedNotice(
                            text = "You blocked $otherName. You won't see their messages.",
                            modifier = Modifier.padding(8.dp),
                            actionLabel = "Unblock",
                            onAction = { safetyViewModel.unblock(otherUid, otherName) }
                        )
                    } else {
                        BlockedNotice(
                            text = "You can't reply to this conversation.",
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
            } else Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { imagePickerLauncher.launch("image/*") },
                        enabled = !uiState.isSendingImage
                    ) {
                        if (uiState.isSendingImage) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Image, contentDescription = "Send photo", tint = LogoBlue)
                        }
                    }
                    OutlinedTextField(
                        value = messageText,
                        onValueChange = {
                            messageText = it
                            if (it.isNotEmpty()) viewModel.onTyping(chatId)
                        },
                        placeholder = { Text("Type a message...") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(24.dp),
                        singleLine = false,
                        maxLines = 4
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            if (messageText.isNotBlank()) {
                                viewModel.sendMessage(chatId, messageText.trim())
                                messageText = ""
                            }
                        },
                        enabled = messageText.isNotBlank()
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send",
                            tint = if (messageText.isNotBlank()) LogoGreen else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    ) { padding ->
        if (uiState.isLoading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(uiState.messages, key = { it.id }) { message ->
                    val isMe = message.senderId == currentUid
                    MessageBubble(
                        text = message.text,
                        imageURL = message.imageURL,
                        isMe = isMe,
                        timestamp = message.timestamp,
                        // Long-press someone else's message to report it
                        onLongPress = if (isMe) null else {
                            {
                                dialogs.report(
                                    ReportTarget(
                                        type = ReportedContentType.CHAT_MESSAGE,
                                        reportedUserId = message.senderId,
                                        reportedUserName = uiState.otherUserName,
                                        contentPath = "chats/$chatId/messages/${message.id}",
                                        contentText = message.text,
                                        contentImageURL = message.imageURL
                                    )
                                )
                            }
                        }
                    )
                }
                if (uiState.showTyping) {
                    item(key = "typing_indicator") {
                        TypingIndicatorBubble()
                    }
                }
            }
        }
    }

    SafetyDialogs(dialogs, safetyViewModel)
}

@Composable
private fun TypingIndicatorBubble() {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Surface(
            shape = RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            val transition = rememberInfiniteTransition(label = "typing")
            val alpha by transition.animateFloat(
                initialValue = 0.3f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(500),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "typingAlpha"
            )
            Text(
                text = "• • •",
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubble(
    text: String,
    isMe: Boolean,
    timestamp: Date?,
    imageURL: String? = null,
    onLongPress: (() -> Unit)? = null
) {
    val alignment = if (isMe) Alignment.CenterEnd else Alignment.CenterStart
    val bgColor = if (isMe) LogoGreen else MaterialTheme.colorScheme.surfaceVariant
    val textColor = if (isMe) Color.White else MaterialTheme.colorScheme.onSurface
    val shape = if (isMe) {
        RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)
    } else {
        RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
    }

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = alignment) {
        Column(
            modifier = Modifier.widthIn(max = 280.dp)
        ) {
            Surface(
                shape = shape,
                color = bgColor,
                modifier = if (onLongPress != null) {
                    Modifier
                        .clip(shape)
                        .combinedClickable(
                            onClick = {},
                            onLongClick = onLongPress,
                            onLongClickLabel = "Report message"
                        )
                } else Modifier
            ) {
                if (imageURL != null) {
                    AsyncImage(
                        model = imageURL,
                        contentDescription = "Photo",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .widthIn(max = 280.dp)
                            .clip(shape)
                    )
                } else {
                    Text(
                        text = text,
                        color = textColor,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            timestamp?.let {
                Text(
                    text = SimpleDateFormat("h:mm a", Locale.getDefault()).format(it),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }
    }
}
