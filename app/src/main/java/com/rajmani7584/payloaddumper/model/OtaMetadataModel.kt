package com.rajmani7584.payloaddumper.model

import android.app.Application
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rajmani7584.payloaddumper.R
import java.io.IOException
import kotlinx.coroutines.Dispatchers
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

    fun open(uri: Uri) {
        if (mutableState.value == OtaMetadataState.Loading) return
        mutableState.value = OtaMetadataState.Loading
        viewModelScope.launch {
            mutableState.value = withContext(Dispatchers.IO) {
                try {
                    val metadata = read(uri)
                    if (metadata == null) {
                        OtaMetadataState.Error(R.string.analyze_metadata_missing)
                    } else {
                        OtaMetadataState.Loaded(metadata)
                    }
                } catch (_: OtaMetadataTooLargeException) {
                    OtaMetadataState.Error(R.string.analyze_metadata_too_large)
                } catch (_: IOException) {
                    OtaMetadataState.Error(R.string.analyze_metadata_read_error)
                } catch (_: SecurityException) {
                    OtaMetadataState.Error(R.string.analyze_metadata_read_error)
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
