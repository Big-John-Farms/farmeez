package com.farmos.mobile.ui.components

import androidx.compose.runtime.Composable
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.ui.navigation.ExtensionHostViewModel

/**
 * Slot on asset detail screens: optional extensions contribute attached
 * documents for the asset. Renders nothing without an extension.
 */
@Composable
fun ExtensionAssetDocs(assetId: String) {
    val host: ExtensionHostViewModel = hiltViewModel()
    host.assetDocumentsEntries.forEach { entry -> entry.Content(assetId) }
}
