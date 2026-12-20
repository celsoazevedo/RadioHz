package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.image.isOwnLogo
import com.celsoazevedo.radiohz.data.model.EditedStation
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * The user's edits of stations, in memory, over [stored]'s stations as the real ones are over the
 * database's. A test reads or sets [edits] directly. Only [station] applies them: the other fakes
 * show a station as stored.
 */
class FakeStationEditRepository(
    private val stored: FakeStationRepository = FakeStationRepository(),
) : StationEditRepository {
    /** Every edit, by its station's ID. */
    val edits = MutableStateFlow<Map<String, StationEdit>>(emptyMap())

    /** Puts [edit] in place of any its station had. */
    fun put(edit: StationEdit) {
        edits.update { it + (edit.stationId to edit) }
    }

    override fun station(stationId: String): Flow<EditedStation?> =
        combine(stored.station(stationId), edits.map { it[stationId] }) { station, edit ->
                station?.let { EditedStation(it, edit) }
            }
            .distinctUntilChanged()

    override suspend fun save(stationId: String, name: String, logo: String, website: String) {
        val original = stored.storedOrNull(stationId) ?: return
        if (original.source == StationSource.Own) return
        val cleanName = cleanText(name, TextCap.StationName)
        val favicon = if (isOwnLogo(logo)) logo else address(logo)
        val homepage = address(website)
        val edit =
            StationEdit(
                stationId,
                name = cleanName.takeIf { it.isNotEmpty() && it != original.name },
                favicon = favicon.takeIf { it.isNotEmpty() && it != original.favicon },
                homepage = homepage.takeIf { it != original.homepage },
            )
        edits.update {
            if (edit == StationEdit(stationId)) it - stationId else it + (stationId to edit)
        }
    }

    override suspend fun reset(stationId: String): StationEdit? {
        val removed = edits.value[stationId]
        edits.update { it - stationId }
        return removed
    }

    override suspend fun restore(edit: StationEdit) {
        val station = stored.storedOrNull(edit.stationId) ?: return
        if (station.source == StationSource.Own || edit == StationEdit(edit.stationId)) return
        put(edit)
    }

    private fun address(raw: String) = webAddressOrNull(raw)?.toString().orEmpty()
}
