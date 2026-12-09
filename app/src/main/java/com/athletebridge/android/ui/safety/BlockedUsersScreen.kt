package com.athletebridge.android.ui.safety

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.athletebridge.android.data.repository.AuthRepository
import com.athletebridge.android.data.repository.ClientRepository
import com.athletebridge.android.data.repository.CoachRepository
import com.athletebridge.android.data.repository.SafetyRepository
import com.athletebridge.android.ui.shared.AvatarView
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BlockedUser(val id: String, val name: String, val photoURL: String? = null)

data class BlockedUsersUiState(
    val isLoading: Boolean = true,
    val users: List<BlockedUser> = emptyList()
)

@HiltViewModel
class BlockedUsersViewModel @Inject constructor(
    private val safetyRepository: SafetyRepository,
    private val coachRepository: CoachRepository,
    private val clientRepository: ClientRepository,
    authRepository: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(BlockedUsersUiState())
    val uiState: StateFlow<BlockedUsersUiState> = _uiState.asStateFlow()

    private val profiles = mutableMapOf<String, BlockedUser>()

    init {
        val uid = authRepository.currentUser?.uid.orEmpty()
        viewModelScope.launch {
            safetyRepository.observeBlockedUserIds(uid).collect { ids ->
                val users = ids.map { id -> profiles[id] ?: lookUp(id).also { profiles[id] = it } }
                    .sortedBy { it.name.lowercase() }
                _uiState.value = BlockedUsersUiState(isLoading = false, users = users)
            }
        }
    }

    /** Name and photo from the coach profile, else the client profile (someone may have deleted theirs). */
    private suspend fun lookUp(id: String): BlockedUser {
        coachRepository.fetchCoach(id)?.takeIf { it.name.isNotBlank() }?.let {
            return BlockedUser(id, it.name, it.photoURLString)
        }
        clientRepository.fetchClient(id)?.takeIf { it.name.isNotBlank() }?.let {
            return BlockedUser(id, it.name)
        }
        return BlockedUser(id, "AthleteBridge user")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockedUsersScreen(
    onBack: () -> Unit,
    viewModel: BlockedUsersViewModel = hiltViewModel(),
    safetyViewModel: SafetyViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val dialogs = rememberSafetyDialogState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Blocked Users") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        when {
            uiState.isLoading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            uiState.users.isEmpty() -> Box(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.Block,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("You haven't blocked anyone", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "To block someone, open the ⋮ menu in a chat or on their profile, review, " +
                            "announcement or player listing.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                item {
                    Text(
                        "You won't see content from people you've blocked, and you can't message them.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
                items(uiState.users, key = { it.id }) { user ->
                    ListItem(
                        leadingContent = { AvatarView(url = user.photoURL, name = user.name, size = 44.dp) },
                        headlineContent = { Text(user.name) },
                        trailingContent = {
                            OutlinedButton(onClick = { safetyViewModel.unblock(user.id, user.name) }) {
                                Text("Unblock")
                            }
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                }
            }
        }
    }

    SafetyDialogs(dialogs, safetyViewModel)
}
