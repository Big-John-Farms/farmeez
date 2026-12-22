package com.farmos.mobile.ui.components
import com.farmos.mobile.ui.theme.LocalFarmeezColors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.farmos.mobile.R
import com.farmos.mobile.data.species.SpeciesCare
import java.util.Locale

// build61 — bilingual species care card shared by the add forms and asset detail screens.
// Text is picked by the device locale; both languages are stored on the asset.
@Composable
fun SpeciesCareCard(care: SpeciesCare, modifier: Modifier = Modifier) {
    val isThai = Locale.getDefault().language.equals("th", ignoreCase = true)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Spa,
                    contentDescription = null,
                    tint = LocalFarmeezColors.current.statusOk,
                    modifier = Modifier.width(20.dp)
                )
                Text(
                    text = stringResource(R.string.species_care_guide),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 6.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isThai) "${care.speciesEn} · ${care.speciesTh}" else "${care.speciesTh} · ${care.speciesEn}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Text(
                text = if (isThai) care.careTh else care.careEn,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
            Row(
                modifier = Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (care.growingDays > 0) {
                    Text(
                        text = stringResource(R.string.species_growing_days, care.growingDays),
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalFarmeezColors.current.statusOk
                    )
                }
                if (care.gestationDays > 0) {
                    Text(
                        text = stringResource(R.string.species_gestation_days, care.gestationDays),
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalFarmeezColors.current.statusOk
                    )
                }
            }
        }
    }
}
