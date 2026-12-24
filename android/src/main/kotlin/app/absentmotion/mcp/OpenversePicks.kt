package app.absentmotion.mcp

// A small CC0 selection from Openverse. Only the catalog fields are bundled.
// Sound is fetched on explicit Play or import, through the usual validated path.
internal fun openversePicks(category: String): List<OvAsset> {
    fun clip(id: String, title: String, creator: String, preview: String, duration: Int, tag: String): OvAsset {
        val number = preview.substringBefore('_')
        return OvAsset(json(
            "id" to id, "title" to title, "creator" to creator, "source" to "freesound",
            "tags" to listOf(json("name" to tag)), "duration" to duration, "filetype" to "mp3",
            "url" to "https://cdn.freesound.org/previews/${number.dropLast(3)}/$preview-hq.mp3",
            "foreign_landing_url" to "https://freesound.org/people/$creator/sounds/$number",
            "license" to "cc0", "license_version" to "1.0",
            "license_url" to "https://creativecommons.org/publicdomain/zero/1.0/"
        ), true)
    }
    return when (category) {
        "SFX" -> listOf(
            clip("1bbebf0f-7b91-431b-af79-58a82c97bf78", "paper sounds", "swordofkings128",
                "398026_7586736", 14090, "turning-pages"),
            clip("346482ff-1ce9-4a18-a925-b75f2cc4cfa3", "Spray Sounds", "TheFlakesMaster",
                "400661_7682129", 9125, "spray"),
            clip("13adbec9-8933-43fa-94ab-d62c9ce8cb84", "Walking Sounds 1.wav", "JohnBelardi",
                "401570_7714957", 60000, "field-recording"),
        )
        "Ambience" -> listOf(
            clip("176706fd-91ab-4ef4-ae62-46ed0351af28", "Teufelsberg ambient sounds 2 - including fabric flapping.wav",
                "dbspin", "396674_255403", 258741, "wind"),
            clip("a6d58309-6b4e-426c-b6db-5810827669c9", "sound scape in york.mp3", "klavo1985",
                "404012_4701691", 875749, "ambience"),
            clip("8b656ad2-cfab-490b-9592-45975d5db125", "hotel large open hallway with heavy wind against roof overhead ceiling beams crack and little hall sounds echo2 Gaza 2016.wav",
                "kyles", "406306_612689", 224182, "wind"),
        )
        else -> emptyList()
    }.filter(Openverse::valid)
}
