package com.therealdeltrex.localeventfinder

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.therealdeltrex.localeventfinder.data.Filters
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AdvancedFilters(f: Filters, places: Boolean, change: (Filters) -> Unit) {
    val tr = LocalLanguage.current
    val context = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(value = f.query, onValueChange = { change(f.copy(query = it)) },
        label = { Text(tr("Search results")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    TextButton(onClick = { expanded = !expanded }) {
        Text(tr("More filters") + (if (f != Filters()) " •" else "") + if (expanded) " ▴" else " ▾")
    }
    if (!expanded) return
    Text(tr("Sort by"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((key,label) in listOf("" to "Default order", "relevance" to "Relevance",
            "distance" to "Distance", "date" to "Date", "price" to "Lowest price")) {
            FilterChip(selected = f.order == key, onClick = { change(f.copy(order = key)) },
                label = { Text(tr(label)) })
        }
    }
    OutlinedTextField(value = f.exclude, onValueChange = { change(f.copy(exclude = it)) },
        label = { Text(tr("Exclude words or phrases (comma-separated)")) },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((key,label) in listOf("" to "Any setting", "indoor" to "Indoor", "outdoor" to "Outdoor")) {
            FilterChip(selected = f.setting == key, onClick = { change(f.copy(setting = key)) },
                label = { Text(tr(label)) })
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = f.wheelchair, onClick = { change(f.copy(wheelchair = !f.wheelchair)) },
            label = { Text(tr("Wheelchair accessible")) })
        FilterChip(selected = f.toilets, onClick = { change(f.copy(toilets = !f.toilets)) },
            label = { Text(tr("Accessible toilets")) })
    }
    if (places) {
        FilterChip(selected = f.openNow, onClick = { change(f.copy(openNow = !f.openNow)) },
            label = { Text(tr("Open now")) })
        TextButton(onClick = {
            val current = runCatching { LocalDate.parse(f.visit) }.getOrElse { LocalDate.now() }
            DatePickerDialog(context, { _,y,m,d -> change(f.copy(visit = LocalDate.of(y,m+1,d).toString())) },
                current.year,current.monthValue-1,current.dayOfMonth).show()
        }) { Text(tr("Open on date") + " " + f.visit) }
        if (f.visit.isNotBlank()) TextButton(onClick = { change(f.copy(visit = "")) }) { Text(tr("Remove")) }
        Text(tr("Uses device time. Check holiday hours with the venue."), style = MaterialTheme.typography.bodySmall)
    } else {
        OutlinedTextField(value = f.maxPrice, onValueChange = {
            if (it.matches(Regex("[0-9]*([.,][0-9]{0,2})?"))) change(f.copy(maxPrice = it))
        }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text(tr("Maximum ticket price")) }, singleLine = true)
        OutlinedTextField(value = f.currency, onValueChange = {
            change(f.copy(currency = it.uppercase().filter { c -> c in 'A'..'Z' }.take(3)))
        }, label = { Text(tr("Currency code")) }, singleLine = true)
    }
    TextButton(onClick = { change(Filters()) }) { Text(tr("Reset search filters")) }
}
