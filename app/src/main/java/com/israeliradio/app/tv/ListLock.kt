package com.israeliradio.app.tv

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * A channel list that only opens with its password, so that it can lie where everyone can fetch it.
 *
 * The password is stretched once (PBKDF2, slow on purpose: a password can only be guessed at a few a second); what comes of it
 * is what a device keeps, never the password itself. Every file has a key of its own made from that, and is closed with AES-GCM,
 * which also notices any change to the file.
 */
object ListLock {
    private const val MARK = "#ONAIR-LOCKED:1"
    private const val ROUNDS = 600_000
    /** Shorter ones can be guessed by a computer that has the file. */
    const val SHORTEST = 12
    private const val SALT = 16; private const val IV = 12

    /** The password doesn't fit, or the file was changed on its way. */
    class Wrong : Exception()

    fun isLocked(text: String) = text.trimStart('\uFEFF', ' ', '\r', '\n').startsWith("#ONAIR-LOCKED:")

    /** What a device keeps of a password. Takes a second or more. (Spaces at the ends and the way letters are put together don't count.) */
    fun keyOf(password: String): String {
        val p = Normalizer.normalize(password.trim(), Normalizer.Form.NFKC)
        val spec = PBEKeySpec(p.toCharArray(), "OnAir locked list 1".toByteArray(), ROUNDS, 256)
        return Base64.getEncoder().encodeToString(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded)
    }

    /** A password that is long enough and easy to type: four words and a number. */
    fun suggest(): String { val r = SecureRandom(); return (1..4).joinToString("-") { WORDS[r.nextInt(WORDS.size)] } + "-" + (100 + r.nextInt(900)) }
    private val WORDS = ("apple arrow autumn baker bamboo banana basket beach berry bird blanket boat book bottle box bread breeze brick bridge brush bubble bucket butter button cabin cactus camel camera candle canoe canyon carpet carrot castle cedar " +
        "chair chalk cheese cherry circle citrus clay cliff clock cloud clover cocoa coffee comet copper coral corn cotton cousin cradle crayon cream cricket crown cup curtain daisy dance desert diamond dolphin door dragon drum duck eagle earth echo " +
        "elbow engine fabric falcon feather fern fiddle field finger flame flute forest fossil fountain fox frost galaxy garden garlic gate ginger giraffe glacier glove goat gold grape gravel guitar hammer harbor harvest hazel helmet hill honey horizon " +
        "horse house iceberg igloo iron island ivory jacket jelly jungle kettle kitchen kite ladder lagoon lake lamp lantern lemon library lily lizard locket lotus magnet mango maple marble market meadow melon mill mirror mitten monkey moon morning " +
        "mountain muffin museum mushroom needle nest night noodle nutmeg oasis ocean olive onion orange orbit orchard otter owl paddle paint palace panda paper parrot peach peanut pearl pebble pencil penguin pepper piano picnic pillow pine planet plum " +
        "pocket pond poppy potato prairie puzzle quartz rabbit radish rain ranch raven ribbon rice river robin rocket roof rose ruby saddle sail salad sand school season shell shirt shoe silver sky snow soap sock spark spider spoon spring star stone " +
        "stream sugar summer sunset swan table tiger timber toast tomato torch tower trail train tree tulip tunnel turtle umbrella valley velvet violet violin wagon walnut water wave whale wheat wheel willow window winter wolf wool yellow zebra").split(" ")

    private fun fileKey(key: String, salt: ByteArray) = SecretKeySpec(Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(Base64.getDecoder().decode(key), "HmacSHA256")); doFinal(salt) }, "AES")

    fun lock(text: String, key: String): String {
        val r = SecureRandom(); val salt = ByteArray(SALT).also(r::nextBytes); val iv = ByteArray(IV).also(r::nextBytes)
        val small = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(text.toByteArray()) } }.toByteArray()
        val body = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, fileKey(key, salt), GCMParameterSpec(128, iv)); updateAAD(MARK.toByteArray()); doFinal(small) }
        return MARK + "\n# A TV channel list for the OnAir app. It opens there, with its password.\n" + Base64.getMimeEncoder(100, byteArrayOf('\n'.code.toByte())).encodeToString(salt + iv + body) + "\n"
    }

    fun open(text: String, key: String, most: Int = 64 * 1024 * 1024): String {
        try {
            val lines = text.trimStart('\uFEFF', ' ', '\r', '\n').lines(); if (lines[0].trim() != MARK) throw Wrong()
            val all = Base64.getMimeDecoder().decode(lines.drop(1).filter { !it.startsWith("#") }.joinToString("\n"))
            if (all.size < SALT + IV + 16) throw Wrong()
            val small = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, fileKey(key, all.copyOf(SALT)), GCMParameterSpec(128, all, SALT, IV)); updateAAD(MARK.toByteArray()); doFinal(all, SALT + IV, all.size - SALT - IV) }
            val out = ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
            GZIPInputStream(ByteArrayInputStream(small)).use { z -> while (true) { val n = z.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > most) throw ListProblem(ListProblem.Kind.TOO_BIG) } }
            return out.toString("UTF-8")
        } catch (e: ListProblem) { throw e } catch (e: GeneralSecurityException) { throw Wrong() } catch (e: IllegalArgumentException) { throw Wrong() } catch (e: java.io.IOException) { throw Wrong() }
    }
}

/** A list that needs its password first. [wrong]: one was tried and didn't fit. */
class LockedList(val text: String, val name: String, val url: String?, val of: String?, val wrong: Boolean) : java.io.IOException("locked")

/** The owner's own list: where its locked file lies. Empty: there is none yet, and nothing of it is shown. (The file is no use without its password.) */
object OwnList { const val LINK = "" }
