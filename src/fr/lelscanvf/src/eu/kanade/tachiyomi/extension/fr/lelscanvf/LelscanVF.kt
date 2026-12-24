package eu.kanade.tachiyomi.extension.fr.lelscanvf

import eu.kanade.tachiyomi.multisrc.fuzzydoodle.FuzzyDoodle

class LelscanVF : FuzzyDoodle("Lelscan-VF", "https://www.lelscanfr.com", "fr") {

    // mmrcms -> FuzzyDoodle
    override val versionId = 2

    override val latestFromHomePage = true

    // None of the blocked genres is in the site's genre list
    override val checkListedTitles = false
}
