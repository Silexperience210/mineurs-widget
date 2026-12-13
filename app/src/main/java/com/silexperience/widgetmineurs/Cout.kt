package com.silexperience.widgetmineurs

import android.content.Context

/**
 * Ce que le parc coûte, à côté de ce qu'il rapporte.
 *
 * Un tableau de bord de minage qui n'affiche que le débit est un tableau de bord qui flatte : sur
 * un parc de 741 W, l'électricité représente plus que l'espérance de bloc. Le dire n'est pas
 * démoralisant, c'est la seule information qui permet de décider quoi couper — et, ici, elle a une
 * nuance qui compte : ces watts sont *dans la maison*, donc une partie remplace un chauffage.
 * L'app affiche les deux, sans trancher à la place de la personne.
 *
 * Les deux paramètres (prix du kWh, taux de change) sont réglables dans l'écran Règles : un tarif
 * codé en dur serait faux dès la prochaine facture, et un taux de change figé encore plus vite.
 */
object Cout {

    data class Bilan(
        val watts: Double,
        val coutJour: Double,
        val coutAn: Double,
        val esperanceJour: Double,
        val satsJour: Double,
        val multiple: Double
    )

    fun tarifKwh(ctx: Context): Double = Reglages.tarifKwhCent(ctx) / 100.0
    fun tauxEuro(ctx: Context): Double = Reglages.tauxEuroCent(ctx) / 100.0

    /** null quand on ne connaît pas la puissance : mieux vaut rien qu'un coût inventé. */
    fun bilan(ctx: Context, watts: Double, satsJour: Double, prixBtcUsd: Double): Bilan? {
        if (watts <= 0.0) return null
        val coutJour = watts * 24.0 / 1000.0 * tarifKwh(ctx)
        val esperance = if (prixBtcUsd > 0 && satsJour > 0)
            satsJour / 1e8 * prixBtcUsd * tauxEuro(ctx) else 0.0
        return Bilan(
            watts = watts,
            coutJour = coutJour,
            coutAn = coutJour * 365.0,
            esperanceJour = esperance,
            satsJour = satsJour,
            multiple = if (esperance > 0) coutJour / esperance else 0.0
        )
    }

    private fun eur(v: Double): String = String.format(Tr.locale(), "%.2f €", v)

    /**
     * Le bilan en une phrase — construite EN ENTIER dans chaque langue, jamais par fragments :
     * l'ordre des mots et la place de la devise changent, et un assemblage de morceaux traduits
     * produit du charabia (« les limits lus »).
     */
    fun phrase(ctx: Context, b: Bilan): String {
        val cout = eur(b.coutJour)
        val an = MinersApi.entier(b.coutAn)
        if (b.esperanceJour <= 0.0) {
            return if (Tr.anglais())
                "electricity $cout/day ($an €/yr) · expected reward unavailable"
            else
                "électricité $cout/jour ($an €/an) · espérance indisponible"
        }
        val esperance = eur(b.esperanceJour)
        val sats = MinersApi.entier(b.satsJour)
        val multiple = String.format(Tr.locale(), "%.1f", b.multiple)
        return if (Tr.anglais()) {
            val verdict = if (b.multiple >= 1.0)
                "electricity costs ${multiple}× the expected reward"
            else "the expected reward covers the electricity"
            "electricity $cout/day ($an €/yr) · expected $esperance/day ($sats sats) · " +
                "$verdict · these watts heat the house"
        } else {
            val verdict = if (b.multiple >= 1.0)
                "l'électricité coûte $multiple× l'espérance"
            else "l'espérance couvre l'électricité"
            "électricité $cout/jour ($an €/an) · espérance $esperance/jour ($sats sats) · " +
                "$verdict · ces watts chauffent la maison"
        }
    }
}
