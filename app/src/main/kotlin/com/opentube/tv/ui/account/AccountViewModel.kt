package com.opentube.tv.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.opentube.tv.data.auth.AuthState
import com.opentube.tv.data.auth.GoogleAuthRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AccountViewModel(
    private val authRepository: GoogleAuthRepository
) : ViewModel() {

    val authState: StateFlow<AuthState> = authRepository.authState

    private val _clientIdInput = MutableStateFlow(authRepository.getCredentials().clientId)
    val clientIdInput: StateFlow<String> = _clientIdInput.asStateFlow()

    private val _clientSecretInput = MutableStateFlow(authRepository.getCredentials().clientSecret)
    val clientSecretInput: StateFlow<String> = _clientSecretInput.asStateFlow()

    private val _isEditingCredentials = MutableStateFlow(false)
    val isEditingCredentials: StateFlow<Boolean> = _isEditingCredentials.asStateFlow()

    private var signInJob: Job? = null

    fun onClientIdChange(value: String) {
        _clientIdInput.value = value
    }

    fun onClientSecretChange(value: String) {
        _clientSecretInput.value = value
    }

    fun openCredentialsEditor() {
        val creds = authRepository.getCredentials()
        _clientIdInput.value = creds.clientId
        _clientSecretInput.value = creds.clientSecret
        _isEditingCredentials.value = true
    }

    fun closeCredentialsEditor() {
        _isEditingCredentials.value = false
    }

    fun saveCredentialsAndContinue() {
        authRepository.saveCredentials(_clientIdInput.value, _clientSecretInput.value)
        _isEditingCredentials.value = false
        if (authRepository.getCredentials().isConfigured) {
            startDeviceSignIn()
        }
    }

    fun startDeviceSignIn() {
        signInJob?.cancel()
        signInJob = viewModelScope.launch {
            val codeResult = authRepository.requestDeviceCode()
            val codeInfo = codeResult.getOrNull() ?: return@launch
            authRepository.pollForAuthorization(codeInfo)
        }
    }

    fun cancelSignIn() {
        signInJob?.cancel()
        authRepository.resetToIdle()
    }

    fun switchAccount(accountKey: String) {
        authRepository.switchAccount(accountKey)
    }

    fun removeAccount(accountKey: String) {
        signInJob?.cancel()
        viewModelScope.launch {
            authRepository.signOutAccount(accountKey)
        }
    }

    fun signOut() {
        signInJob?.cancel()
        viewModelScope.launch {
            authRepository.signOut()
        }
    }

    class Factory(
        private val authRepository: GoogleAuthRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AccountViewModel(authRepository) as T
        }
    }
}
