package com.celsoazevedo.radiohz.data

import androidx.room.withTransaction
import com.celsoazevedo.radiohz.data.db.EditedStationRow
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.StationEditEntity
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.image.isOwnLogo
import com.celsoazevedo.radiohz.data.model.EditedStation
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The user's edits of stations, in the database (docs/data.md, station edits). */
internal class RoomStationEditRepository(private val database: RadioHzDatabase) :
    StationEditRepository {
    private val dao = database.stationDao()

    override fun station(stationId: String): Flow<EditedStation?> =
        dao.editedStation(stationId).map { it?.toModel() }.distinctUntilChanged()

    override suspend fun save(stationId: String, name: String, logo: String, website: String) =
        database.withTransaction {
            val original = dao.stationEntity(stationId) ?: return@withTransaction
            if (original.source == StoredSource.OWN) return@withTransaction
            val favicon = if (isOwnLogo(logo)) logo else webAddress(logo)
            val edit = editOf(original, name, favicon, website)
            if (edit == null) dao.deleteEdit(stationId) else dao.upsertEdit(edit)
        }

    override suspend fun reset(stationId: String): StationEdit? = database.withTransaction {
        val removed = dao.edit(stationId) ?: return@withTransaction null
        dao.deleteEdit(stationId)
        removed.toModel()
    }

    override suspend fun restore(edit: StationEdit) = database.withTransaction {
        val station = dao.stationEntity(edit.stationId) ?: return@withTransaction
        if (station.source == StoredSource.OWN) return@withTransaction
        if (edit.name == null && edit.favicon == null && edit.homepage == null) {
            return@withTransaction
        }
        dao.upsertEdit(StationEditEntity(edit.stationId, edit.name, edit.favicon, edit.homepage))
    }
}

/**
 * The user's edit of [original], a station as its source has it, with [name], [favicon] and
 * [website] as given, or null when it changes nothing of the source's: the name cleaned and capped
 * as any station's, the website in its canonical form, or empty for none. [favicon] is already a
 * web address in its canonical form, the name of a logo from the phone, or empty. A field the
 * source has the same, a null one, and an empty name or logo, are kept as the source has them
 * (null). Save and import make an edit alike.
 */
internal fun editOf(
    original: StationEntity,
    name: String?,
    favicon: String?,
    website: String?,
): StationEditEntity? {
    val cleanName = cleanText(name, TextCap.StationName)
    val homepage = website?.let(::webAddress)
    val edit =
        StationEditEntity(
            original.id,
            name = cleanName.takeIf { it.isNotEmpty() && it != original.name },
            favicon = favicon?.takeIf { it.isNotEmpty() && it != original.favicon },
            homepage = homepage?.takeIf { it != original.homepage },
        )
    return edit.takeUnless { it.name == null && it.favicon == null && it.homepage == null }
}

/** [raw] as a web address in its canonical form, or empty when it is not one. */
internal fun webAddress(raw: String): String = webAddressOrNull(raw)?.toString().orEmpty()

private fun StationEditEntity.toModel() = StationEdit(stationId, name, favicon, homepage)

private fun EditedStationRow.toModel() = EditedStation(station.toModel(), edit?.toModel())
