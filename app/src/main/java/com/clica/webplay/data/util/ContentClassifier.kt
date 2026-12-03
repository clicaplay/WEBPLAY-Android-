package com.clica.webplay.data.util

import java.text.Normalizer

data class ChannelAnalysisResult(
    val logicalKey: String,
    val displayName: String,
    val qualityLabel: String,
    val qualityRank: Int
)

object ContentClassifier {

    private val diacriticsRegex = "\\p{InCombiningDiacriticalMarks}+".toRegex()
    private val multiSpaceRegex = "\\s+".toRegex()

    // Termos fortes para categorias adultas
    private val adultCategoryPatterns = listOf(
        "\\badult[oa]?s?\\b".toRegex(),
        "\\bxxx\\b".toRegex(),
        "\\berotic[oa]?s?\\b".toRegex(),
        "\\bporn[o]?\\b".toRegex(),
        "(?:^|\\s|\\[|\\()\\+?18\\+?(?:$|\\s|\\]|\\))".toRegex(),
        "\\bhentai\\b".toRegex(),
        "\\bplayboy\\b".toRegex(),
        "\\bsextreme\\b".toRegex(),
        "\\bsexy\\s*hot\\b".toRegex(),
        "\\bsexy\\s*prive\\b".toRegex(),
        "\\bvenus\\b".toRegex(),
        "\\bpriv[e]\\b".toRegex(),
        "\\bproibidao\\b".toRegex(),
        "\\bsexo\\b".toRegex(),
        "\\bonlyfans\\b".toRegex(),
        "\\bnsfw\\b".toRegex(),
        "\\bfor\\s*adults\\b".toRegex()
    )

    // Termos explícitos para títulos/metadados (evita falsos positivos em filmes comuns)
    private val adultTitlePatterns = listOf(
        "\\bxxx\\b".toRegex(),
        "\\bporn[o]?\\b".toRegex(),
        "\\berotic[oa]?\\b".toRegex(),
        "\\bhentai\\b".toRegex(),
        "\\bplayboy\\b".toRegex(),
        "\\bsextreme\\b".toRegex(),
        "\\bsexy\\s*hot\\b".toRegex(),
        "\\bsexy\\s*prive\\b".toRegex(),
        "\\bbrazzers\\b".toRegex(),
        "\\bbangbros\\b".toRegex(),
        "\\bxvideos\\b".toRegex(),
        "\\bredtube\\b".toRegex(),
        "\\bpornhub\\b".toRegex(),
        "(?:\\[|\\()\\+?18\\+?(?:\\]|\\))".toRegex(),
        "\\bproibidao\\b".toRegex(),
        "\\bsexo\\s+explicito\\b".toRegex(),
        "\\badulto\\s*18\\b".toRegex()
    )

    private val qualityPatterns = listOf(
        Triple("(?:\\b|[\\[\\(\\|\\-])(?:4k|uhd|2160p)(?:\\b|[\\]\\)\\|\\-])".toRegex(), "4K", 400),
        Triple("(?:\\b|[\\[\\(\\|\\-])(?:full\\s*hd|fullhd|fhd|1080p)(?:\\b|[\\]\\)\\|\\-])".toRegex(), "Full HD", 300),
        Triple("(?:\\b|[\\[\\(\\|\\-])(?:hd|720p)(?:\\b|[\\]\\)\\|\\-])".toRegex(), "HD", 200),
        Triple("(?:\\b|[\\[\\(\\|\\-])(?:sd|480p|360p)(?:\\b|[\\]\\)\\|\\-])".toRegex(), "SD", 100)
    )

    private val stripTagRegexes = listOf(
        "[\\[\\(][^\\]\\)]*(?:4k|uhd|2160p|full\\s*hd|fullhd|fhd|1080p|hd|720p|sd|480p|h\\.?265|hevc|h\\.?264|60\\s*fps|30\\s*fps|backup|bkp|alt|alternativo|opc\\s*\\d*|opcao\\s*\\d*)[^\\]\\)]*[\\]\\)]".toRegex(RegexOption.IGNORE_CASE),
        "\\b(?:4k|uhd|2160p|full\\s*hd|fullhd|fhd|1080p|hd|720p|sd|480p|360p|h\\.?265|hevc|h\\.?264|60\\s*fps|30\\s*fps|backup|bkp|alt|alternativo)\\b".toRegex(RegexOption.IGNORE_CASE),
        "\\b(?:opc|opcao|link|sinal|server|srv)\\s*\\d+\\b".toRegex(RegexOption.IGNORE_CASE),
        "[¹²³⁴⁵]".toRegex()
    )

    private val countryPrefixRegex = "^(?:br|pt|us|uk)\\s*[:\\|\\-]\\s*".toRegex(RegexOption.IGNORE_CASE)
    private val punctuationCleanRegex = "[\\|\\-\\[\\]\\(\\)_:]+".toRegex()
    private val trailingPunctRegex = "[\\|\\-\\[\\]\\(\\)_:]+$".toRegex()
    private val nonAlphaNumRegex = "[^a-z0-9]+".toRegex()

    // Normalização conservadora de localidades brasileiras:
    // Mantém SP separado de RJ, MG, etc., mas unifica "Band SP" com "Band São Paulo"
    private val localityReplacements = listOf(
        "\\bsao\\s+paulo\\b|\\bsp\\b".toRegex() to "sao paulo",
        "\\brio\\s+de\\s+janeiro\\b|\\brio\\b|\\brj\\b".toRegex() to "rio de janeiro",
        "\\bminas\\s+gerais\\b|\\bminas\\b|\\bmg\\b".toRegex() to "minas gerais",
        "\\bbahia\\b|\\bba\\b".toRegex() to "bahia",
        "\\bparana\\b|\\bpr\\b".toRegex() to "parana",
        "\\brio\\s+grande\\s+do\\s+sul\\b|\\brs\\b".toRegex() to "rio grande do sul",
        "\\bsanta\\s+catarina\\b|\\bsc\\b".toRegex() to "santa catarina",
        "\\bpernambuco\\b|\\bpe\\b".toRegex() to "pernambuco",
        "\\bceara\\b|\\bce\\b".toRegex() to "ceara",
        "\\bgoias\\b|\\bgo\\b".toRegex() to "goias",
        "\\bdistrito\\s+federal\\b|\\bbrasilia\\b|\\bdf\\b".toRegex() to "brasilia",
        "\\bespirito\\s+santo\\b|\\bes\\b".toRegex() to "espirito santo",
        "\\bpara\\b|\\bpa\\b".toRegex() to "para",
        "\\bamazonas\\b|\\bam\\b".toRegex() to "amazonas"
    )

    private val displaySpRegex = "\\bSP\\b$".toRegex(RegexOption.IGNORE_CASE)
    private val displayRjRegex = "\\bRJ\\b$".toRegex(RegexOption.IGNORE_CASE)
    private val displayMgRegex = "\\bMG\\b$".toRegex(RegexOption.IGNORE_CASE)

    fun normalize(input: String): String {
        return Normalizer.normalize(input.lowercase().trim(), Normalizer.Form.NFD)
            .replace(diacriticsRegex, "")
            .replace(multiSpaceRegex, " ")
    }

    /**
     * Classifica conteúdo adulto combinando:
     * 1. Flag is_adult fornecida pelo servidor Xtream Codes
     * 2. Nome da categoria
     * 3. Título e metadados explícitos
     */
    fun isAdultContent(
        title: String,
        category: String,
        apiAdultFlag: String? = null
    ): Boolean {
        val flag = apiAdultFlag?.trim()?.lowercase()
        if (flag == "1" || flag == "true" || flag == "yes") return true

        val normCat = normalize(category)
        if (adultCategoryPatterns.any { it.containsMatchIn(normCat) }) return true

        val normTitle = normalize(title)
        if (adultTitlePatterns.any { it.containsMatchIn(normTitle) }) return true

        return false
    }

    /**
     * Analisa um canal de TV ao vivo, extraindo sua chave lógica unificada,
     * nome limpo para exibição e qualidade realmente informada pelo servidor.
     */
    fun analyzeLiveChannel(rawName: String): ChannelAnalysisResult {
        val norm = normalize(rawName)

        var qualityLabel = "Padrão"
        var qualityRank = 50
        for ((regex, label, rank) in qualityPatterns) {
            if (regex.containsMatchIn(norm)) {
                qualityLabel = label
                qualityRank = rank
                break
            }
        }

        var cleanedKeyText = norm.replace(countryPrefixRegex, "")
        for (regex in stripTagRegexes) {
            cleanedKeyText = cleanedKeyText.replace(regex, " ")
        }
        cleanedKeyText = cleanedKeyText
            .replace(punctuationCleanRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()

        var canonical = cleanedKeyText
        for ((regex, replacement) in localityReplacements) {
            canonical = canonical.replace(regex, replacement)
        }
        canonical = canonical.replace(multiSpaceRegex, " ").trim()

        val key = canonical.replace(nonAlphaNumRegex, "_").trim('_')
            .ifBlank { norm.replace(nonAlphaNumRegex, "_").trim('_') }

        var display = rawName.trim().replace(countryPrefixRegex, "")
        for (regex in stripTagRegexes) {
            display = display.replace(regex, " ")
        }
        display = display
            .replace(trailingPunctRegex, "")
            .replace(multiSpaceRegex, " ")
            .trim()
            .replace(displaySpRegex, "São Paulo")
            .replace(displayRjRegex, "Rio de Janeiro")
            .replace(displayMgRegex, "Minas Gerais")
            .ifBlank { rawName.trim() }

        return ChannelAnalysisResult(
            logicalKey = key,
            displayName = display,
            qualityLabel = qualityLabel,
            qualityRank = qualityRank
        )
    }
}
