package io.github.arnavdugad.healthvault.ui

import io.github.arnavdugad.healthvault.R
import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.arnavdugad.healthvault.core.crypto.WrongKeyException
import io.github.arnavdugad.healthvault.data.repo.UnsupportedFileException
import io.github.arnavdugad.healthvault.data.vault.LowStorageException
import io.github.arnavdugad.healthvault.data.vault.TooLargeException
import io.github.arnavdugad.healthvault.data.sync.*
import io.github.arnavdugad.healthvault.pdf.PdfUnreadable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** One line at the foot of the screen, with an optional way back. */
class Message(val text: (Context) -> String, val action: ((Context) -> String)? = null, val undo: (() -> Unit)? = null)

@Singleton
class Messages @Inject constructor() {
    val flow = MutableSharedFlow<Message>(extraBufferCapacity = 8)
    fun say(text: (Context) -> String) { flow.tryEmit(Message(text)) }
    fun undo(text: (Context) -> String, back: () -> Unit) { flow.tryEmit(Message(text, { it.getString(R.string.undo) }, back)) }
}

/** What went wrong, in words that say what can be done. Details stay in debug builds only. */
fun problem(c: Context, e: Throwable): String = when (e) {
    is LowStorageException -> c.getString(R.string.there_is_not_enough_free_storage_free_some_s)
    is TooLargeException -> c.getString(R.string.this_file_is_too_large)
    is UnsupportedFileException -> c.getString(R.string.this_kind_of_file_cannot_be_added_use_a_pdf)
    is PdfUnreadable -> if (e.needsPassword) c.getString(R.string.this_pdf_is_locked_with_a_password_remove_th) else c.getString(R.string.this_pdf_is_damaged_and_cannot_be_read)
    is WrongKeyException -> c.getString(R.string.wrong_password_or_the_file_is_damaged)
    is io.github.arnavdugad.healthvault.data.backup.NewerBackupException -> c.getString(R.string.this_backup_comes_from_a_newer_version_updat)
    is io.github.arnavdugad.healthvault.data.backup.DamagedBackupException -> c.getString(R.string.this_backup_is_damaged_or_incomplete)
    is NotReachedException -> c.getString(R.string.the_other_phone_cannot_be_reached_put_both_p)
    is io.github.arnavdugad.healthvault.core.crypto.StrangerException -> c.getString(R.string.that_code_is_no_longer_valid_show_a_new_one)
    is DeclinedException -> c.getString(R.string.the_other_phone_did_not_agree_nothing_was_se)
    is OtherVersionException -> if (e.older) c.getString(R.string.the_other_phone_has_an_older_version_of_heal) else c.getString(R.string.the_other_phone_has_a_newer_version_of_healt)
    is java.net.SocketTimeoutException -> c.getString(R.string.the_other_phone_stopped_answering_nothing_wa)
    is java.net.SocketException, is java.io.EOFException -> c.getString(R.string.the_connection_was_lost_nothing_was_changed)
    else -> c.getString(R.string.that_did_not_work_please_try_again)
}

abstract class Vm(val messages: Messages) : ViewModel() {
    protected fun <T> Flow<T>.keep(): StateFlow<T?> = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    fun act(block: suspend CoroutineScope.() -> Unit) = viewModelScope.launch { try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("HealthVault", "Action failed", e); messages.say { problem(it, e) } } }
}
