package com.calendarwidget.android.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.calendarwidget.android.calendarCore
import com.calendarwidget.shared.sharing.BlockedPerson
import com.calendarwidget.shared.sharing.ReportReason
import com.calendarwidget.shared.sharing.Share
import com.calendarwidget.shared.sharing.ShareKind
import com.calendarwidget.shared.sharing.ShareLevel
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Apple
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class Account(val id: String, val email: String, val displayName: String = "")

data class PeopleState(
    val account: Account? = null,
    val shares: List<Share> = emptyList(),
    val blocked: List<BlockedPerson> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
)

/** The account, connections and what is shared with whom. */
class PeopleViewModel(app: Application) : AndroidViewModel(app) {
    private val core = app.calendarCore
    private val _state = MutableStateFlow(PeopleState())
    val state: StateFlow<PeopleState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            core.supabase.auth.sessionStatus
                .map { status ->
                    (status as? SessionStatus.Authenticated)?.session?.user?.let { Account(it.id, it.email.orEmpty()) }
                }
                .distinctUntilChanged()
                .collect { account ->
                    _state.value = PeopleState(account = account)
                    if (account != null) refresh()
                }
        }
    }

    fun signInWithGoogle() = run { core.supabase.auth.signInWith(Google) }
    fun signInWithApple() = run { core.supabase.auth.signInWith(Apple) }

    fun refresh() = run { reload() }

    fun requestConnection(email: String) = run {
        core.requestConnection(email)
        reload()
    }

    fun acceptConnection(id: String) = run {
        core.sharing.acceptConnection(id)
        reload()
    }

    fun removeConnection(id: String) = run {
        core.sharing.removeConnection(id)
        reload()
    }

    fun block(userId: String, reason: ReportReason?, note: String) = run {
        core.sharing.block(userId, reason, note.trim())
        reload()
    }

    fun unblock(userId: String) = run {
        core.sharing.unblock(userId)
        reload()
    }

    fun setShareLevel(viewerId: String, kind: ShareKind, calendarKey: String?, level: ShareLevel) = run {
        core.setShareLevel(viewerId, kind, calendarKey, level)
        reload()
    }

    fun setDisplayName(name: String) = run {
        val account = state.value.account ?: return@run
        core.sharing.setDisplayName(account.id, name.trim())
        reload()
    }

    fun signOut() = run { core.signOut() }

    fun deleteAccount() = run { core.deleteAccount() }

    private suspend fun reload() {
        val account = state.value.account ?: return
        core.syncSharing()
        val shares = core.sharing.ownShares(account.id)
        val blocked = core.sharing.blocked()
        val name = core.sharing.displayName(account.id)
        _state.update { current ->
            // The user may have signed out while this was loading.
            if (current.account?.id != account.id) current
            else current.copy(account = account.copy(displayName = name), shares = shares, blocked = blocked)
        }
    }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, failed = false) }
            val failed = try {
                block()
                false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("PeopleViewModel", "Backend call failed", e)
                true
            }
            _state.update { it.copy(loading = false, failed = failed) }
        }
    }
}
