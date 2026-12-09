package com.silexperience.widgetmineurs

import android.animation.TimeAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * « Horizon des événements » : le parc rendu comme un trou noir de Schwarzschild, nourri par les shares.
 *
 * Android 13+ : lancer de rayons RELATIVISTE dans un shader AGSL. Chaque pixel suit un photon dont la
 * trajectoire est courbée par la gravité (géodésique nulle de Schwarzschild intégrée en cartésien :
 * a = −1,5·h²·x/r⁵, rayon de Schwarzschild = 1). Traversée du plan du disque → émission (plusieurs
 * traversées = images secondaires) ; passage sous r = 1 → noir ; échappée → étoiles déviées.
 * Le disque suit la physique : bord intérieur à l'ISCO (r = 3), profil de température de
 * Shakura-Sunyaev, rotation képlérienne, décalage Doppler relativiste + rougissement gravitationnel.
 * L'anneau de photons, l'arc au-dessus de l'ombre et l'asymétrie gauche/droite ne sont PAS dessinés :
 * ils émergent du calcul.
 *
 * Par-dessus, en Canvas, projetées avec la même caméra : une particule par share acceptée (spirale
 * képlérienne jusqu'à l'ISCO puis plongée), une étincelle rouge par share rejetée.
 * Tout est mesuré : rotation ∝ débit réel, éclat ∝ charge du parc, particules = shares réelles.
 */
class HorizonView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    private var vitesse = 0.6f
    private var eclat = 1f
    private var onde = 0f
    private var ondeCouleur = Color.WHITE
    var centreY = 0.6f

    private var temps = 0f
    private var image = 0
    private val animateur = TimeAnimator()

    private class Particule(var r: Float, var a: Float, val rejet: Boolean, var vie: Float = 1f, val taille: Float)
    private val particules = ArrayList<Particule>()
    private val enAttente = ArrayList<Pair<Float, Boolean>>()
    private val peinture = Paint(Paint.ANTI_ALIAS_FLAG)
    private val traine = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    // Un compilateur de shaders peut refuser le programme (mesuré : « program is too large ») :
    // dans ce cas, repli en dégradés plutôt qu'un plantage au lancement.
    private val shader: Any? = if (Build.VERSION.SDK_INT >= 33) {
        try { RuntimeShader(AGSL) } catch (e: Throwable) { null }
    } else null
    private val fond = Paint()
    private var noeud: Any? = null           // RenderNode (API 29+) de la couche demi-résolution

    init {
        animateur.setTimeListener { _, total, delta ->
            temps = total / 1000f
            avancer(min(delta, 60L) / 1000f)
            // ~30 images/s : le lancer de rayons coûte cher, la fluidité perçue reste bonne
            if (++image % 2 == 0) invalidate()
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); animateur.start() }
    override fun onDetachedFromWindow() { animateur.cancel(); super.onDetachedFromWindow() }
    override fun onVisibilityAggregated(visible: Boolean) {
        super.onVisibilityAggregated(visible)
        if (visible) { if (!animateur.isStarted) animateur.start() else animateur.resume() } else animateur.pause()
    }

    fun alimenter(ths: Double, charge: Double, acceptees: Int, rejetees: Int, intervalle: Float = 10f) {
        vitesse = (0.35 + 0.9 * (ths / (ths + 20.0))).toFloat()
        eclat = charge.coerceIn(0.15, 1.0).toFloat()
        val n = min(acceptees, 40)
        val m = min(rejetees, 8)
        for (i in 0 until n) enAttente.add(temps + Random.nextFloat() * intervalle to false)
        for (i in 0 until m) enAttente.add(temps + Random.nextFloat() * intervalle to true)
    }

    fun onde(couleur: Int = Ui.ORANGE) { onde = 1f; ondeCouleur = couleur }

    private fun avancer(dt: Float) {
        if (onde > 0f) onde = (onde - dt / 1.8f).coerceAtLeast(0f)
        val it = enAttente.iterator()
        while (it.hasNext()) {
            val (t, rejet) = it.next()
            if (t <= temps) {
                it.remove()
                val a = Random.nextFloat() * 2f * PI.toFloat()
                particules.add(if (!rejet) Particule(r = 11f + Random.nextFloat() * 3f, a = a, rejet = false,
                    taille = 1.5f + Random.nextFloat() * 0.8f)
                else Particule(r = 3.5f, a = a, rejet = true, taille = 2f))
            }
        }
        val p = particules.iterator()
        while (p.hasNext()) {
            val q = p.next()
            if (!q.rejet) {
                // képlérien (M = 0,5) accéléré pour la lisibilité ; dérive lente vers l'ISCO puis plongée
                q.a += dt * vitesse * 6f * 0.7071f / (q.r * sqrt(q.r))
                q.r -= dt * (if (q.r > 3f) 0.9f else 6f)
                if (q.r < 1.4f) p.remove()
            } else {
                q.r += dt * 7f
                q.a += dt * 0.3f
                q.vie -= dt * 1.1f
                if (q.vie <= 0f) p.remove()
            }
        }
    }

    // ── caméra (identique au shader) ──
    private val dCam = 22f
    private val k = 1.6f
    /** Caméra qui respire : ±1,1° autour de 5,7°, cycle d'environ 90 s. */
    private fun elevation(): Float = 0.10f + 0.02f * sin(temps * 0.07f)

    /** Projection perspective (sans lentille) d'un point du disque (r, angle) ; null s'il est derrière. */
    private fun ecran(r: Float, a: Float, w: Float, h: Float): FloatArray? {
        val el = elevation()
        val camY = dCam * sin(el); val camZ = -dCam * cos(el)
        val fY = -camY / dCam; val fZ = -camZ / dCam
        val upY = fZ; val upZ = -fY
        val px = r * cos(a); val pz = r * sin(a)
        val ry = -camY; val rz = pz - camZ
        val z = ry * fY + rz * fZ
        if (z <= 0.5f) return null
        val x = px / z / k
        val y = (ry * upY + rz * upZ) / z / k
        return floatArrayOf(w / 2f + x * h, h * centreY - y * h, z)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (Build.VERSION.SDK_INT >= 33 && shader != null) {
            val s = shader as RuntimeShader
            // demi-résolution : le lancer de rayons tourne sur ¼ des pixels dans une couche GPU,
            // agrandie à l'affichage (disque flou par nature ; particules nettes par-dessus)
            val e = if (c.isHardwareAccelerated) ECHELLE else 1f
            val lw = w / e; val lh = h / e
            s.setFloatUniform("res", lw, lh)
            s.setFloatUniform("t", temps)
            s.setFloatUniform("vitesse", vitesse)
            s.setFloatUniform("eclat", eclat)
            s.setFloatUniform("onde", onde)
            s.setFloatUniform("cy", centreY)
            s.setFloatUniform("el", elevation())
            fond.shader = s
            if (e > 1f) {
                val n = (noeud ?: android.graphics.RenderNode("horizon").also { noeud = it }) as android.graphics.RenderNode
                n.setPosition(0, 0, lw.toInt().coerceAtLeast(1), lh.toInt().coerceAtLeast(1))
                n.pivotX = 0f; n.pivotY = 0f
                n.scaleX = e; n.scaleY = e
                n.setUseCompositingLayer(true, null)
                val rc = n.beginRecording()
                rc.drawRect(0f, 0f, lw, lh, fond)
                n.endRecording()
                c.drawRenderNode(n)
            } else {
                c.drawRect(0f, 0f, w, h, fond)
            }
        } else {
            replis(c, w, h)
        }
        dessinerParticules(c, w, h)
    }

    private fun dessinerParticules(c: Canvas, w: Float, h: Float) {
        val cx = w / 2f; val cyE = h * centreY
        val rOmbre = h * (2.6f / dCam / k)                // ombre apparente (b = 3√3/2)
        for (q in particules) {
            val e = ecran(q.r, q.a, w, h) ?: continue
            val x = e[0]; val y = e[1]; val z = e[2]
            // derrière le trou et dans son ombre : invisible
            if (z > dCam && (x - cx) * (x - cx) + (y - cyE) * (y - cyE) < rOmbre * rOmbre) continue
            if (!q.rejet) {
                val chaleur = ((7f - q.r) / 4f).coerceIn(0f, 1f)
                val couleur = melange(Ui.ORANGE, 0xFFFFF1DC.toInt(), chaleur)
                // apparition / disparition en fondu : jamais de point qui « pop »
                val fondu = (((14f - q.r) / 1.5f).coerceIn(0f, 1f)) * (((q.r - 1.4f) / 1.2f).coerceIn(0f, 1f))
                peinture.color = couleur; peinture.alpha = (38 * fondu).toInt()
                c.drawCircle(x, y, q.taille * 3.2f, peinture)
                peinture.alpha = (90 * fondu).toInt()
                c.drawCircle(x, y, q.taille * 1.5f, peinture)
                peinture.alpha = (240 * fondu).toInt()
                c.drawCircle(x, y, q.taille * 0.6f, peinture)
                peinture.alpha = 255
            } else {
                peinture.color = 0xFFFF453A.toInt()
                peinture.alpha = (220 * q.vie).toInt().coerceIn(0, 255)
                c.drawCircle(x, y, q.taille * (1f + (1f - q.vie)), peinture)
                peinture.alpha = 255
            }
        }
        if ((Build.VERSION.SDK_INT < 33 || shader == null) && onde > 0f) {
            val rayon = h * (0.15f + (1f - onde) * 1.0f)
            peinture.style = Paint.Style.STROKE; peinture.strokeWidth = 2f + 8f * onde
            peinture.color = ondeCouleur; peinture.alpha = (220 * onde).toInt()
            c.drawOval(cx - rayon, cyE - rayon * 0.15f, cx + rayon, cyE + rayon * 0.15f, peinture)
            peinture.style = Paint.Style.FILL; peinture.alpha = 255
        }
    }

    /** Repli Android < 13 : composition en dégradés, sans lancer de rayons. */
    private fun replis(c: Canvas, w: Float, h: Float) {
        c.drawColor(0xFF020304.toInt())
        val cx = w / 2f; val cy = h * centreY
        val rO = h * 0.085f
        val halo = Paint(Paint.ANTI_ALIAS_FLAG)
        halo.shader = RadialGradient(cx, cy, rO * 2.4f,
            intArrayOf(0x00000000, 0xDDFF9A3C.toInt(), 0x00000000), floatArrayOf(0.38f, 0.46f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, rO * 2.4f, halo)
        val disque = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = h * 0.03f }
        disque.color = Ui.ORANGE; disque.alpha = (200 * eclat).toInt()
        c.drawOval(cx - h * 0.42f, cy - h * 0.035f, cx + h * 0.42f, cy + h * 0.035f, disque)
        peinture.color = Color.BLACK
        c.drawCircle(cx, cy, rO, peinture)
    }

    private fun melange(a: Int, b: Int, f: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt())

    companion object {
        /** Facteur de réduction du lancer de rayons (2 = un quart des pixels). */
        const val ECHELLE = 2f

        internal const val AGSL = """
uniform float2 res;
uniform float t;
uniform float vitesse;
uniform float eclat;
uniform float onde;
uniform float cy;
uniform float el;

float hachage(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
float bruit(float2 p) {
    float2 i = floor(p); float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hachage(i), b = hachage(i + float2(1, 0)), c = hachage(i + float2(0, 1)), d = hachage(i + float2(1, 1));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}
float fbm(float2 p) {
    float v = 0.0; float a = 0.5;
    for (int i = 0; i < 5; i++) { v += a * bruit(p); p = p * 2.02 + float2(1.7, 9.2); a *= 0.5; }
    return v;
}
float fbmOrbite(float2 p) {
    float v = 0.0; float a = 0.5; float2 f = float2(1.0, 1.0);
    for (int i = 0; i < 4; i++) { v += a * bruit(p * f + float2(1.7 * float(i), 9.2)); f *= float2(2.2, 1.08); a *= 0.5; }
    return v;
}
float3 corpsNoir(float x) {
    x = clamp(x, 0.0, 2.0);
    float3 c = float3(1.0, clamp(0.18 + 0.62 * x, 0.0, 1.0), clamp(-0.15 + 0.75 * x * x, 0.0, 1.0));
    return c + float3(-0.12, 0.0, 0.14) * smoothstep(1.25, 1.8, x);   // décalé vers le bleu
}

// matière du disque à (rayon, angle) : filaments le long de l'orbite, doux en rayon, sans couture
float matiere(float rr, float phi) {
    float u0 = (fract(phi / 6.2831853 + 0.5)) * 36.0;
    float2 c1 = float2(u0, rr * 0.32);
    float2 c2 = float2(u0 - 36.0, rr * 0.32);
    float w = smoothstep(32.0, 36.0, u0);
    float fil = mix(fbmOrbite(c1), fbmOrbite(c2), w);
    float grumeaux = mix(bruit(c1 * float2(3.0, 1.0)), bruit(c2 * float2(3.0, 1.0)), w);
    return clamp(0.55 + 1.1 * (fil - 0.47) + 0.18 * (grumeaux - 0.5), 0.25, 1.4);
}

// émission du disque au point q (plan y = 0), photon de direction vn : rgb = couleur, a = opacité
float4 emission(float3 q, float3 vn) {
    float rr = length(q.xz);
    float om = 0.7071 / (rr * sqrt(rr));                       // Ω képlérien, M = 0,5
    // « flow map » : deux couches qui tournent chacune un cycle court puis se réinitialisent en fondu
    // croisé. Sans ça, la rotation différentielle enroule le bruit à l'infini → sillons de vinyle.
    float Tc = 7.0;
    float fa = fract(t / Tc); float fb = fract(t / Tc + 0.5);
    float wa = 1.0 - abs(2.0 * fa - 1.0);
    float phiA = atan(q.z, q.x) - om * fa * Tc * vitesse * 2.2;
    float phiB = atan(q.z, q.x) - om * fb * Tc * vitesse * 2.2 + 2.1;
    float dens = mix(matiere(rr, phiB), matiere(rr, phiA), wa);
    // Shakura-Sunyaev : T ∝ r^-3/4 (1 - √(3/r))^1/4, normalisé à son maximum
    float x = 3.0 / rr;
    float T = pow(x, 0.75) * pow(max(1.0 - sqrt(x), 0.0005), 0.25) / 0.488;
    // Doppler relativiste + rougissement gravitationnel
    float vo = sqrt(0.5 / max(rr - 1.0, 0.2));
    float3 vdir = normalize(float3(-q.z, 0.0, q.x));
    float3 e = -normalize(vn);
    float gam = 1.0 / sqrt(max(1.0 - vo * vo, 0.05));
    float g = sqrt(1.0 - 1.0 / rr) / (gam * (1.0 - vo * dot(vdir, e)));
    float I = pow(T, 2.2) * pow(g, 2.4) * dens * (0.35 + 0.85 * eclat) * 1.6;
    float bord = smoothstep(2.9, 3.25, rr) * (1.0 - smoothstep(10.0, 15.0, rr));
    float alpha = bord * clamp(0.45 + 0.45 * dens, 0.0, 0.95);
    float3 c = corpsNoir(T * g) * I;
    float ro = 3.0 + (1.0 - onde) * 12.0;                       // onde de choc (record / bloc)
    c += float3(1.0, 0.9, 0.7) * onde * 3.0 * exp(-pow((rr - ro) / 0.35, 2.0));
    return float4(c, alpha);
}

half4 main(float2 fc) {
    float2 uv = (fc - float2(0.5 * res.x, cy * res.y)) / res.y;
    uv.y = -uv.y;

    float D = 22.0; float K = 1.6;
    float3 cam = float3(0.0, D * sin(el), -D * cos(el));
    float3 fwd = normalize(-cam);
    float3 droite = normalize(cross(float3(0.0, 1.0, 0.0), fwd));
    float3 haut = cross(fwd, droite);
    float3 v = normalize(fwd + (uv.x * droite + uv.y * haut) * K);
    float3 p = cam;
    float3 hv = cross(p, v);
    float h2 = dot(hv, hv);
    float b = sqrt(h2);                       // paramètre d'impact ; capture si b < 3√3/2 (r_s = 1)

    // 1) suivre le photon ; noter ses trois premières traversées du plan du disque
    float absorbe = 0.0;
    int n = 0;
    float3 q1 = float3(0.0); float3 d1 = float3(0.0);
    float3 q2 = float3(0.0); float3 d2 = float3(0.0);
    float3 q3 = float3(0.0); float3 d3 = float3(0.0);
    for (int i = 0; i < 150; i++) {
        float r = length(p);
        float dt = r < 4.0 ? clamp(0.03 * r * r, 0.01, 0.4) : clamp(0.07 * r, 0.2, 1.3);
        float3 vn = v - 1.5 * h2 * p / (r * r * r * r * r) * dt;
        float3 pn = p + vn * dt;
        if (p.y * pn.y < 0.0) {
            float3 q = mix(p, pn, p.y / (p.y - pn.y));
            float rr = length(q.xz);
            if (rr > 2.9 && rr < 15.0) {
                if (n == 0) { q1 = q; d1 = vn; } else if (n == 1) { q2 = q; d2 = vn; } else if (n == 2) { q3 = q; d3 = vn; }
                n++;
            }
        }
        p = pn; v = vn;
        if (dot(p, p) < 1.0) { break; }
        if (n >= 3) break;
        if (dot(p, p) > 2025.0 && dot(p, v) > 0.0) break;
    }

    // 2) émission des traversées, de la plus proche à la plus lointaine (compositing avant → arrière)
    float3 col = float3(0.0);
    float a = 0.0;
    if (n > 0) { float4 e1 = emission(q1, d1); col += (1.0 - a) * e1.rgb * e1.a; a += (1.0 - a) * e1.a; }
    if (n > 1) { float4 e2 = emission(q2, d2); col += (1.0 - a) * e2.rgb * e2.a; a += (1.0 - a) * e2.a; }
    if (n > 2) { float4 e3 = emission(q3, d3); col += (1.0 - a) * e3.rgb * e3.a; a += (1.0 - a) * e3.a; }

    // bord de l'ombre : critère analytique, net et continu (l'intégration seule hésite pixel à pixel)
    float ciel_vis = smoothstep(2.598, 2.66, b);
    // anneau de photons : lumière qui a frôlé l'orbite photonique (b juste au-dessus du critique)
    float photon = exp(-pow((b - 2.615) / 0.045, 2.0)) * (0.5 + 0.5 * eclat);
    col += (1.0 - a) * float3(1.0, 0.86, 0.66) * photon * 0.9;
    if (ciel_vis > 0.0 && a < 0.97) {
        float3 dirF = normalize(v);
        float2 sp = float2(atan(dirF.z, dirF.x), asin(clamp(dirF.y, -1.0, 1.0))) * 70.0;
        float2 cell = floor(sp);
        float hs = hachage(cell);
        float etoile = step(0.988, hs) * smoothstep(0.30, 0.0, length(fract(sp) - 0.5));
        float3 teinteE = mix(float3(1.0, 0.85, 0.7), float3(0.7, 0.8, 1.0), hachage(cell + 2.3));
        float3 ciel = teinteE * etoile * (0.2 + 0.8 * hachage(cell + 5.1)) * 0.9;
        ciel += float3(0.10, 0.08, 0.12) * pow(fbm(sp * 0.04), 3.0) * 0.6;
        col += (1.0 - a) * ciel * ciel_vis;
    }

    col = 1.0 - exp(-col * 1.15);
    col *= 1.0 - 0.45 * smoothstep(0.45, 1.05, length(uv * float2(0.7, 1.0)));
    col += (hachage(fc + fract(t)) - 0.5) / 255.0;
    return half4(half3(col), 1.0);
}
"""
    }
}
