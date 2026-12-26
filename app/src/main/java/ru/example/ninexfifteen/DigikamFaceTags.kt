package ru.example.ninexfifteen

import android.database.sqlite.SQLiteDatabase

internal data class FaceMark(
    val tagId: Long,
    val region: FaceRegion,
    val confirmed: Boolean,
    val storedRegion: String,
)

internal object DigikamFaceTags {
    fun load(database: SQLiteDatabase, imageId: Long): List<FaceMark> = buildList {
        database.rawQuery(
            """SELECT tagid, property, value FROM ImageTagProperties
                WHERE imageid = ? AND property IN ('tagRegion', 'autodetectedFace')""",
            arrayOf(imageId.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val value = cursor.getString(2) ?: continue
                val region = FaceRegion.parse(value) ?: continue
                add(FaceMark(cursor.getLong(0), region, cursor.getString(1) == "tagRegion", value))
            }
        }
    }.distinct()

    fun specialTagIds(database: SQLiteDatabase): Set<Long> = buildSet {
        database.rawQuery(
            "SELECT tagid FROM TagProperties WHERE property IN ('unknownPerson', 'unconfirmedPerson')",
            null,
        ).use { cursor -> while (cursor.moveToNext()) add(cursor.getLong(0)) }
    }

    fun hasRegionsTable(database: SQLiteDatabase): Boolean = database.rawQuery(
        "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'ImageTagProperties'", null,
    ).use { it.moveToFirst() }

    fun hasConfirmedFace(database: SQLiteDatabase, imageId: Long, tagId: Long): Boolean = database.rawQuery(
        "SELECT 1 FROM ImageTagProperties WHERE imageid = ? AND tagid = ? AND property = 'tagRegion' LIMIT 1",
        arrayOf(imageId.toString(), tagId.toString()),
    ).use { it.moveToFirst() }

    fun update(database: SQLiteDatabase, imageId: Long, region: FaceRegion, previous: FaceMark?, tag: DigikamLibrary.Tag?) {
        if (previous?.confirmed == true && previous.tagId == tag?.id && previous.region == region) return

        if (previous != null) {
            val pair = arrayOf(imageId.toString(), previous.tagId.toString())
            val property = if (previous.confirmed) "tagRegion" else "autodetectedFace"
            val removed = database.delete(
                "ImageTagProperties", "imageid = ? AND tagid = ? AND property = ? AND value = ?",
                pair + arrayOf(property, previous.storedRegion),
            )
            check(removed > 0) { "This face mark has already changed. Reopen it and try again." }
            if (previous.confirmed) {
                database.delete(
                    "ImageTagProperties", "imageid = ? AND tagid = ? AND property = 'faceToTrain' AND value IN (?, ?)",
                    pair + arrayOf(previous.storedRegion, previous.region.toXml()),
                )
                if (previous.tagId != tag?.id && !hasConfirmedFace(database, imageId, previous.tagId)) {
                    database.delete("ImageTags", "imageid = ? AND tagid = ?", pair)
                }
            } else {
                // digiKam keeps a separate index entry for a suggested (unconfirmed) person.
                val prefix = "${previous.tagId},autodetectedFace,"
                database.delete(
                    "ImageTagProperties", "imageid = ? AND property = 'autodetectedPerson' AND value IN (?, ?) " +
                        "AND tagid IN (SELECT tagid FROM TagProperties WHERE property = 'unconfirmedPerson')",
                    arrayOf(imageId.toString(), prefix + previous.storedRegion, prefix + previous.region.toXml()),
                )
            }
        }
        if (tag != null) {
            val isPerson = database.rawQuery(
                "SELECT 1 FROM TagProperties WHERE tagid = ? AND property = 'person' LIMIT 1",
                arrayOf(tag.id.toString()),
            ).use { it.moveToFirst() }
            if (!isPerson) {
                database.execSQL("INSERT INTO TagProperties (tagid, property, value) VALUES (?, 'person', ?)", arrayOf(tag.id, tag.name))
                database.execSQL("INSERT INTO TagProperties (tagid, property, value) VALUES (?, 'faceEngineId', ?)", arrayOf(tag.id, tag.name))
            }
            if (load(database, imageId).none { it.confirmed && it.tagId == tag.id && it.region == region }) {
                database.execSQL(
                    "INSERT INTO ImageTagProperties (imageid, tagid, property, value) VALUES (?, ?, 'tagRegion', ?)",
                    arrayOf(imageId, tag.id, region.toXml()),
                )
            }
        }
    }
}
