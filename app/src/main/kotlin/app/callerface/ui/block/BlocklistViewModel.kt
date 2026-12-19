package app.callerface.ui.block

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.callerface.core.block.BlockEngine
import app.callerface.data.db.BlockRuleEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BlocklistViewModel @Inject constructor(
    private val blockEngine: BlockEngine,
) : ViewModel() {

    val rules: StateFlow<List<BlockRuleEntity>> = blockEngine.observeRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun remove(number: String) {
        viewModelScope.launch { blockEngine.unblock(number) }
    }

    fun block(number: String, label: String? = null) {
        viewModelScope.launch { blockEngine.block(number, label) }
    }
}
