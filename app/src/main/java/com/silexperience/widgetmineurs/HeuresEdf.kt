package com.silexperience.widgetmineurs

import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Le calendrier tarifaire EDF hors Tempo (janvier 2026 → été 2027 : les plages
 * « heures creuses » Enedis bougent, mais l'option Week-end garde ses règles).
 *
 *  - « Option Week-end » (Zen Week-End / Vert Électrique Week-End) : tout le
 *    samedi, le dimanche et les jours fériés nationaux sont au prix bas ; en
 *    semaine, un seul prix.
 *  - « Heures Creuses + Week-end » : les mêmes jours, plus 8 h creuses chaque
 *    nuit en semaine (plages fixées par Enedis pour le compteur).
 *
 * Fonctions pures (date + heure en entrée) : la règle s'éprouve sans Android.
 */
object HeuresEdf {

    /** Vrai si la fréquence doit être RÉDUITE (heures pleines). */
    fun estReduit(
        jour: LocalDate,
        heure: Int,
        heuresCreusesSemaine: Boolean,
        debutHc: Int,
        finHc: Int
    ): Boolean {
        val dow = jour.dayOfWeek
        if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) return false
        if (estFerie(jour)) return false
        if (!heuresCreusesSemaine) return true
        val creux = if (debutHc > finHc) {
            heure >= debutHc || heure < finHc
        } else {
            heure in debutHc until finHc
        }
        return !creux
    }

    /** Jours fériés nationaux français (Pas-de-Calais excepté, hors Alsace-Moselle). */
    fun estFerie(jour: LocalDate): Boolean {
        val an = jour.year
        val paques = paques(an)
        return jour == LocalDate.of(an, 1, 1) ||
            jour == LocalDate.of(an, 5, 1) ||
            jour == LocalDate.of(an, 5, 8) ||
            jour == LocalDate.of(an, 7, 14) ||
            jour == LocalDate.of(an, 8, 15) ||
            jour == LocalDate.of(an, 11, 1) ||
            jour == LocalDate.of(an, 11, 11) ||
            jour == LocalDate.of(an, 12, 25) ||
            jour == paques.plusDays(1) ||   // lundi de Pâques
            jour == paques.plusDays(39) ||  // Ascension
            jour == paques.plusDays(50)     // lundi de Pentecôte
    }

    /** Dimanche de Pâques — algorithme grégorien anonyme (Meeus/Jones/Butcher). */
    fun paques(an: Int): LocalDate {
        val a = an % 19
        val b = an / 100
        val c = an % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val mois = (h + l - 7 * m + 114) / 31
        val jour = ((h + l - 7 * m + 114) % 31) + 1
        return LocalDate.of(an, mois, jour)
    }
}
