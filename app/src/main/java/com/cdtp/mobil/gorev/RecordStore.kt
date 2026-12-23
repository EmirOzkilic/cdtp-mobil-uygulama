package com.cdtp.mobil.gorev

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature

/** Telefonun anahtar kasasındaki imza anahtarı; dışarı alınamaz. Uygulama silinirse o da silinir. */
class PhoneSigner : Signer {
    private val store = KeyStore.getInstance("AndroidKeyStore").apply {
        load(null)
        if (!containsAlias(ALIAS)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").run {
                initialize(
                    KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                        .setDigests(KeyProperties.DIGEST_SHA256).build(),
                )
                generateKeyPair()
            }
        }
    }

    override val publicKey: ByteArray = store.getCertificate(ALIAS).publicKey.encoded

    override fun sign(data: ByteArray): ByteArray = Signature.getInstance(Record.ALGORITHM).run {
        initSign(store.getKey(ALIAS, null) as PrivateKey)
        update(data)
        sign()
    }

    private companion object {
        const val ALIAS = "test-kaydi"
    }
}

/** Kayıtlar uygulamanın kendi klasöründe durur; başka uygulamalar ulaşamaz. */
class RecordStore(context: Context) {
    private val dir = File(context.filesDir, "kayitlar")

    /** En yeni önce. */
    fun list(): List<String> = dir.list()?.filter { it.endsWith(".json") }?.sortedDescending().orEmpty()

    fun read(name: String): String = File(dir, name).readText()

    fun save(name: String, text: String) {
        dir.mkdirs()
        // Yarım kalan yazma, bitmiş kayıt gibi görünmesin.
        val part = File(dir, "$name.part")
        part.writeText(text)
        check(part.renameTo(File(dir, name))) { "kayıt yazılamadı" }
    }
}
