package app.androidrik.rikkahub.ui.pages.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.SettingsStore
import kotlinx.coroutines.launch

class ProfileVM(
    private val settingsStore: SettingsStore,
) : ViewModel() {
    fun updateDisplaySetting(transform: (DisplaySetting) -> DisplaySetting) {
        viewModelScope.launch {
            settingsStore.update { current ->
                current.copy(displaySetting = transform(current.displaySetting))
            }
        }
    }
}
