package com.rajmani7584.payloaddumper.model

import android.app.Application
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rajmani7584.payloaddumper.R
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class OtaMetadataModel(application: Application) : AndroidViewModel(application) {
    private val mutableState = MutableStateFlow<OtaMetadataState>(OtaMetadataState.Idle)
    val state = mutableState.asStateFlow()

    private val reader = OtaMetadataReader {
        application.resources.openRawResource(R.raw.ota_metadata_descriptor)
    }

    private var loadJob: Job? = null

    fun open(uri: Uri) = load(R.string.analyze_metadata_read_error) { read(uri) }

    fun openUrl(value: String) {
        val uri = try {
            URI(value.trim())
        } catch (_: URISyntaxException) {
            null
        }
        val scheme = uri?.scheme?.lowercase()
        if (uri?.host.isNullOrEmpty() || (scheme != "http" && scheme != "https")) {
            mutableState.value = OtaMetadataState.Error(R.string.analyze_invalid_url)
            return
        }
        load(R.string.analyze_network_error) {
            val coroutineContext = currentCoroutineContext()
            reader.read(checkNotNull(uri).toURL(), coroutineContext::ensureActive)
        }
    }

    fun cancel() {
        loadJob?.cancel()
        mutableState.value = OtaMetadataState.Idle
    }

    private fun load(@StringRes readError: Int, readMetadata: suspend () -> OtaMetadata?) {
        if (mutableState.value == OtaMetadataState.Loading) return
        mutableState.value = OtaMetadataState.Loading
        loadJob = viewModelScope.launch {
            mutableState.value = withContext(Dispatchers.IO) {
                try {
                    val metadata = readMetadata()
                    if (metadata == null) {
                        OtaMetadataState.Error(R.string.analyze_metadata_missing)
                    } else {
                        OtaMetadataState.Loaded(metadata)
                    }
                } catch (_: OtaMetadataTooLargeException) {
                    OtaMetadataState.Error(R.string.analyze_metadata_too_large)
                } catch (_: IOException) {
                    OtaMetadataState.Error(readError)
                } catch (_: SecurityException) {
                    OtaMetadataState.Error(readError)
                }
            }
        }
    }

    private suspend fun read(uri: Uri): OtaMetadata? {
        val resolver = getApplication<Application>().contentResolver
        val descriptor = resolver.openFileDescriptor(uri, "r")
            ?: throw IOException("Could not open OTA package")
        val coroutineContext = currentCoroutineContext()
        ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { stream ->
            return if (descriptor.statSize >= 0) {
                reader.read(stream.channel)
            } else {
                reader.read(stream, coroutineContext::ensureActive)
            }
        }
    }
}

internal sealed interface OtaMetadataState {
    data object Idle : OtaMetadataState
    data object Loading : OtaMetadataState
    data class Loaded(val metadata: OtaMetadata) : OtaMetadataState
    data class Error(@StringRes val message: Int) : OtaMetadataState
}
