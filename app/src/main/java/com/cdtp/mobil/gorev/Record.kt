package com.cdtp.mobil.gorev

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlin.math.round

/** Kaydı imzalayan anahtar. Telefonda özel anahtar cihazın kasasından çıkmaz. */
interface Signer {
    /** X.509 biçiminde açık anahtar. */
    val publicKey: ByteArray
    fun sign(data: ByteArray): ByteArray
}

/** Kaydedilmiş testin ekranda gösterilen hâli. */
data class SavedTest(
    val title: String,
    val startedAt: String,
    val passed: Boolean,
    val points: Int,
    val summary: String,
    val simulated: Boolean,
    val checks: List<Check>,
    val sha256: String,
)

enum class Verdict(val ok: Boolean, val text: String) {
    ORIGINAL(true, "Kayıt özgün: bu telefonda üretilmiş ve değiştirilmemiş."),
    CHANGED(false, "Kayıt değiştirilmiş: imzası tutmuyor."),
    OTHER_PHONE(false, "Bu kayıt başka bir telefonda imzalanmış, burada doğrulanamaz."),
    NOT_A_RECORD(false, "Bu dosya bir test kaydı değil."),
}

/**
 * Test kaydı. İçerik düz metin olarak saklanır; SHA-256 özeti ve ECDSA imzası yanındadır.
 * Özet tek başına yetmez, çünkü değiştiren kişi özeti de yeniden hesaplayabilir.
 */
object Record {
    fun write(result: Result, samples: List<Sample>, startedAt: String, robot: String, simulated: Boolean, signer: Signer): String {
        val body = JSONObject()
            .put("surum", 1)
            .put("gorev", result.task.name)
            .put("baslik", result.task.label + (result.direction?.let { " (${it.label.lowercase(TR)})" } ?: ""))
            .put("kod", result.task.code)
            .put("baslangic", startedAt)
            .put("sureMs", result.durationMs)
            .put("bitis", result.end.label)
            .put("kare", result.frames)
            .put("paket", result.packets)
            .put("robot", robot)
            .put("simulator", simulated)
            .put("gecti", result.passed)
            .put("puan", result.points)
            .put("olcutler", JSONArray(result.checks.map {
                JSONObject().put("ad", it.name).put("gecti", it.passed).put("aciklama", it.detail).put("sartname", it.fromSpec)
            }))
            .put("ornekler", JSONArray(samples.map(::sample)))
            .toString()
        val bytes = body.toByteArray()
        return JSONObject()
            .put("kayit", body)
            .put("sha256", sha256(bytes))
            .put("imza", Base64.getEncoder().encodeToString(signer.sign(bytes)))
            .put("anahtar", Base64.getEncoder().encodeToString(signer.publicKey))
            .toString(1)
    }

    private fun sample(s: Sample) = JSONObject()
        .put("ms", s.ms).put("goruldu", s.tracked).put("hareket", s.motion.label)
        .put("ileri", r(s.forward)).put("sol", r(s.left)).put("donus", r(s.turned, 10.0))
        .putOpt("istasyona", s.toStation?.let { r(it) }).putOpt("kutu", s.box)
        .putOpt("egim", s.tilt?.let { r(it, 100.0) }).putOpt("sarj", s.charging).putOpt("batarya", s.battery)
        .putOpt("robot", s.robot?.label).putOpt("mod", s.mode)

    fun verify(text: String, publicKey: ByteArray): Verdict = try {
        val o = JSONObject(text)
        val bytes = o.getString("kayit").toByteArray()
        val key = Base64.getDecoder().decode(o.getString("anahtar"))
        val signature = Base64.getDecoder().decode(o.getString("imza"))
        val valid = o.getString("sha256") == sha256(bytes) && Signature.getInstance(ALGORITHM).run {
            initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(key)))
            update(bytes)
            verify(signature)
        }
        when {
            !valid -> Verdict.CHANGED
            !key.contentEquals(publicKey) -> Verdict.OTHER_PHONE
            else -> Verdict.ORIGINAL
        }
    } catch (e: JSONException) {
        Verdict.NOT_A_RECORD
    } catch (e: IllegalArgumentException) { // bozuk Base64
        Verdict.CHANGED
    } catch (e: java.security.GeneralSecurityException) { // bozuk anahtar ya da imza
        Verdict.CHANGED
    }

    /** Okunamayan kayıtta null. */
    fun read(text: String): SavedTest? = try {
        val o = JSONObject(text)
        val b = JSONObject(o.getString("kayit"))
        val checks = b.getJSONArray("olcutler")
        SavedTest(
            title = b.getString("baslik"),
            startedAt = b.getString("baslangic"),
            passed = b.getBoolean("gecti"),
            points = b.getInt("puan"),
            summary = String.format(
                TR, "%.1f s · %s · %d kare, %d paket",
                b.getLong("sureMs") / 1000.0, b.getString("bitis"), b.getInt("kare"), b.getInt("paket"),
            ),
            simulated = b.getBoolean("simulator"),
            checks = List(checks.length()) { i ->
                checks.getJSONObject(i).run {
                    Check(getString("ad"), getBoolean("gecti"), getString("aciklama"), getBoolean("sartname"))
                }
            },
            sha256 = o.getString("sha256"),
        )
    } catch (e: JSONException) {
        null
    }

    const val ALGORITHM = "SHA256withECDSA"
    private val TR = java.util.Locale.forLanguageTag("tr")

    private fun r(v: Double, k: Double = 1000.0) = round(v * k) / k

    private fun sha256(b: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
}
