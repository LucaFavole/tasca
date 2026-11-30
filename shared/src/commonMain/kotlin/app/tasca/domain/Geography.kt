package app.tasca.domain

/** Developed or emerging, as MSCI classifies a market. */
enum class Market(val label: String) { DEVELOPED("Developed markets"), EMERGING("Emerging markets") }

/** MSCI's split of the world into five buckets; offshore domiciles and anything unclassified belong to none. */
enum class Region(val label: String) {
    NORTH_AMERICA("North America"),
    EUROPE("Europe"),
    JAPAN("Japan"),
    PACIFIC("Asia-Pacific developed"),
    EMERGING("Emerging markets");

    val market: Market get() = if (this == EMERGING) Market.EMERGING else Market.DEVELOPED

    companion object {
        private val byCode: Map<String, Region> = buildMap {
            fun add(region: Region, codes: String) = codes.split(' ').forEach { put(it, region) }
            // Puerto Rico, Guam and the US Virgin Islands are the US; the French overseas departments are France.
            add(NORTH_AMERICA, "US CA PR GU VI")
            // Israel follows MSCI, which groups it with developed Europe.
            add(EUROPE, "AT BE CH DE DK ES FI FR GB IE IT LU NL NO PT SE IS LI MC AD SM VA FO GL GP MQ RE GF YT IL")
            add(JAPAN, "JP")
            // Macau's companies list in Hong Kong and sit in MSCI's developed indexes.
            add(PACIFIC, "AU NZ HK SG MO")
            // Korea follows MSCI: emerging. Every real country not above is emerging or frontier.
            add(
                EMERGING,
                "CN TW IN KR BR MX ZA SA AE TH MY ID PL GR CZ HU TR CL PE CO PH EG QA KW RU RO VN KH AR AZ BG BH CY EC EE HR " +
                    "KZ LT LV MA MT OM PY SI SK UY GT NG KE PK BD LK JO LB TN UA RS CR DO JM TT BW GH CI SN MN GE AM UZ BY BA MK " +
                    "ME AL MD IR IQ SV HN NI BO VE CU ET TZ UG ZM ZW AO MZ NA BN LA MM NP CM GA DZ LY SD KG TJ TM PS",
            )
        }

        /**
         * The region of a country by its ISO 3166 alpha-2 code; null for offshore domiciles such as the Cayman
         * Islands, for non-countries and for codes not in the table, so they never pass for emerging markets.
         */
        fun of(code: String): Region? = byCode[code]
    }
}

/** English names of the countries funds and stocks report, by ISO 3166 alpha-2 code. */
object Countries {
    private val names: Map<String, String> = mapOf(
        "US" to "United States", "CA" to "Canada", "PR" to "Puerto Rico", "GU" to "Guam", "VI" to "US Virgin Islands",
        "AT" to "Austria", "BE" to "Belgium", "CH" to "Switzerland", "DE" to "Germany", "DK" to "Denmark", "ES" to "Spain",
        "FI" to "Finland", "FR" to "France", "GB" to "United Kingdom", "IE" to "Ireland", "IT" to "Italy", "LU" to "Luxembourg",
        "NL" to "Netherlands", "NO" to "Norway", "PT" to "Portugal", "SE" to "Sweden", "IS" to "Iceland", "LI" to "Liechtenstein",
        "MC" to "Monaco", "AD" to "Andorra", "SM" to "San Marino", "VA" to "Vatican City", "FO" to "Faroe Islands",
        "GL" to "Greenland", "GP" to "Guadeloupe", "MQ" to "Martinique", "RE" to "Réunion", "GF" to "French Guiana",
        "YT" to "Mayotte", "IL" to "Israel", "JP" to "Japan", "AU" to "Australia", "NZ" to "New Zealand", "HK" to "Hong Kong",
        "SG" to "Singapore", "MO" to "Macau", "CN" to "China", "TW" to "Taiwan", "IN" to "India", "KR" to "South Korea",
        "BR" to "Brazil", "MX" to "Mexico", "ZA" to "South Africa", "SA" to "Saudi Arabia", "AE" to "United Arab Emirates",
        "TH" to "Thailand", "MY" to "Malaysia", "ID" to "Indonesia", "PL" to "Poland", "GR" to "Greece", "CZ" to "Czechia",
        "HU" to "Hungary", "TR" to "Turkey", "CL" to "Chile", "PE" to "Peru", "CO" to "Colombia", "PH" to "Philippines",
        "EG" to "Egypt", "QA" to "Qatar", "KW" to "Kuwait", "RU" to "Russia", "RO" to "Romania", "VN" to "Vietnam",
        "KH" to "Cambodia", "AR" to "Argentina", "AZ" to "Azerbaijan", "BG" to "Bulgaria", "BH" to "Bahrain", "CY" to "Cyprus",
        "EC" to "Ecuador", "EE" to "Estonia", "HR" to "Croatia", "KZ" to "Kazakhstan", "LT" to "Lithuania", "LV" to "Latvia",
        "MA" to "Morocco", "MT" to "Malta", "OM" to "Oman", "PY" to "Paraguay", "SI" to "Slovenia", "SK" to "Slovakia",
        "UY" to "Uruguay", "GT" to "Guatemala", "NG" to "Nigeria", "KE" to "Kenya", "PK" to "Pakistan", "BD" to "Bangladesh",
        "LK" to "Sri Lanka", "JO" to "Jordan", "LB" to "Lebanon", "TN" to "Tunisia", "UA" to "Ukraine", "RS" to "Serbia",
        "CR" to "Costa Rica", "DO" to "Dominican Republic", "JM" to "Jamaica", "TT" to "Trinidad and Tobago", "BW" to "Botswana",
        "GH" to "Ghana", "CI" to "Ivory Coast", "SN" to "Senegal", "MN" to "Mongolia", "GE" to "Georgia", "AM" to "Armenia",
        "UZ" to "Uzbekistan", "BY" to "Belarus", "BA" to "Bosnia and Herzegovina", "MK" to "North Macedonia", "ME" to "Montenegro",
        "AL" to "Albania", "MD" to "Moldova", "IR" to "Iran", "IQ" to "Iraq", "SV" to "El Salvador", "HN" to "Honduras",
        "NI" to "Nicaragua", "BO" to "Bolivia", "VE" to "Venezuela", "CU" to "Cuba", "ET" to "Ethiopia", "TZ" to "Tanzania",
        "UG" to "Uganda", "ZM" to "Zambia", "ZW" to "Zimbabwe", "AO" to "Angola", "MZ" to "Mozambique", "NA" to "Namibia",
        "BN" to "Brunei", "LA" to "Laos", "MM" to "Myanmar", "NP" to "Nepal", "CM" to "Cameroon", "GA" to "Gabon",
        "DZ" to "Algeria", "LY" to "Libya", "SD" to "Sudan", "KG" to "Kyrgyzstan", "TJ" to "Tajikistan", "TM" to "Turkmenistan",
        "PS" to "Palestine",
        "KY" to "Cayman Islands", "BM" to "Bermuda", "JE" to "Jersey", "GG" to "Guernsey", "IM" to "Isle of Man",
        "VG" to "British Virgin Islands", "PA" to "Panama", "BS" to "Bahamas", "MU" to "Mauritius", "LR" to "Liberia",
        "MH" to "Marshall Islands", "CW" to "Curaçao", "GI" to "Gibraltar", "BB" to "Barbados", "AI" to "Anguilla",
        "TC" to "Turks and Caicos Islands", "SC" to "Seychelles", "AW" to "Aruba", "BZ" to "Belize",
    )

    /** Other ways Yahoo writes a country. */
    private val aliases = mapOf(
        "USA" to "US", "United States of America" to "US", "UK" to "GB", "Korea" to "KR", "Republic of Korea" to "KR",
        "Czech Republic" to "CZ", "Türkiye" to "TR", "Macao" to "MO", "Curacao" to "CW", "Reunion" to "RE",
        "Côte d'Ivoire" to "CI", "Bosnia & Herzegovina" to "BA", "Trinidad & Tobago" to "TT",
    )

    private val byName: Map<String, String> =
        (names.entries.associate { it.value.lowercase() to it.key } + aliases.mapKeys { it.key.lowercase() })

    /** The English name of [code], or the code itself when it isn't in the table. */
    fun name(code: String): String = names[code] ?: code

    /** The code of a country as Yahoo writes it in a company's profile, such as "Italy"; null when unknown. */
    fun code(englishName: String): String? = byName[englishName.trim().lowercase()]

    internal val codes: Set<String> get() = names.keys
}
