package com.glassui.app.ime

import android.content.Context
import com.glassui.app.Prefs

/** Tiny suggestion engine: a common French word list plus the words you type. */
object Words {
    private val base = (
        "je tu il elle on nous vous ils elles le la les un une des de du et à au aux en dans pour par sur avec sans " +
        "est suis es sommes êtes sont ai as a avons avez ont été être avoir faire fait fais vais va allons allez vont " +
        "pas plus ne que qui quoi quand comment pourquoi où mais ou donc car si oui non merci bonjour bonsoir salut " +
        "bien très trop tout tous toute toutes rien personne quelque chose aussi encore déjà toujours jamais peut-être " +
        "ce cette ces cet mon ma mes ton ta tes son sa ses notre nos votre vos leur leurs moi toi lui eux " +
        "aujourd'hui demain hier maintenant après avant ce soir matin midi semaine week-end ans jour jours heure heures minutes " +
        "temps travail maison voiture école boulot rendez-vous message appel téléphone photo vidéo musique film " +
        "veux veut voulez peux peut pouvez dois doit devez sais sait savez crois pense aime adore préfère " +
        "venir viens vient partir pars part arriver arrive attendre attends voir vois vu dire dis dit prendre prends " +
        "manger mange boire bois dormir dors sortir sors rentrer rentre appeler appelle envoyer envoie regarder regarde " +
        "bon bonne super génial trop cool grave vraiment juste petit grand nouveau nouvelle dernier dernière premier première " +
        "ok d'accord exactement parfait désolé désolée pardon s'il plaît stp svp mdr ptdr jsp tkt " +
        "chez ici là-bas loin près entre contre depuis pendant vers chaque autre même comme alors ensuite enfin " +
        "projet client argent prix payer facture idée équipe réunion entreprise design logo site application"
        ).split(' ').filter { it.isNotBlank() }

    private val user = HashMap<String, Int>()
    private var loaded = false

    private fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        Prefs.str(ctx, KbCfg.WORDS).split('|').forEach {
            val p = it.split(':')
            if (p.size == 2) user[p[0]] = p[1].toIntOrNull() ?: 1
        }
    }

    fun learn(ctx: Context, w: String) {
        val word = w.trim().lowercase()
        if (word.length < 2 || word.length > 24 || word.any { it.isDigit() }) return
        load(ctx)
        user[word] = (user[word] ?: 0) + 1
        if (user.size > 1500) user.entries.sortedBy { it.value }.take(300).forEach { user.remove(it.key) }
        Prefs.setStr(ctx, KbCfg.WORDS, user.entries.sortedByDescending { it.value }.take(1500).joinToString("|") { "${it.key}:${it.value}" })
    }

    fun suggest(ctx: Context, prefix: String): List<String> {
        if (prefix.isEmpty()) return emptyList()
        load(ctx)
        val p = prefix.lowercase()
        val scored = HashMap<String, Int>()
        for ((w, n) in user) if (w.startsWith(p) && w != p) scored[w] = 100 + n * 10 - w.length
        for ((i, w) in base.withIndex()) if (w.startsWith(p) && w != p) scored.putIfAbsent(w, 60 - i / 20 - w.length)
        // accent-insensitive match: "a" -> "à", "ecole" -> "école"
        val bare = strip(p)
        if (scored.size < 3) for (w in base) if (strip(w).startsWith(bare) && w != p) scored.putIfAbsent(w, 20 - w.length)
        val out = scored.entries.sortedByDescending { it.value }.map { it.key }.take(3)
        val caps = prefix.first().isUpperCase()
        return out.map { if (caps) it.replaceFirstChar { c -> c.titlecase() } else it }
    }

    private fun strip(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
}
