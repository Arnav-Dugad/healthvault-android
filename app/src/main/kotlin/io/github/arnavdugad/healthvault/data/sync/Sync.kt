@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
package io.github.arnavdugad.healthvault.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.provider.Settings.Global
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.BuildConfig
import io.github.arnavdugad.healthvault.core.crypto.Channel
import io.github.arnavdugad.healthvault.core.crypto.Invitation
import io.github.arnavdugad.healthvault.core.crypto.Link
import io.github.arnavdugad.healthvault.core.crypto.VaultCrypto
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.backup.Backup
import io.github.arnavdugad.healthvault.data.backup.Merge
import io.github.arnavdugad.healthvault.data.backup.Snapshot
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.Documents
import io.github.arnavdugad.healthvault.data.repo.Indexer
import io.github.arnavdugad.healthvault.data.repo.People
import io.github.arnavdugad.healthvault.data.vault.FileVault
import io.github.arnavdugad.healthvault.reminders.Reminders
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.Closeable
import java.io.IOException
import java.net.*
import javax.inject.Inject
import javax.inject.Singleton

/** One person as the other phone may see them before anybody has agreed to anything. */
@Serializable data class Card(val id: String, val name: String, val hue: Int = 0, val birthDay: Long? = null, val documents: Int = 0, val results: Int = 0)
/** [closed] are people who are on this phone and were left out. Only their random number is told, so that they are not mistaken for new ones. */
@Serializable data class Hello(val format: Int = 1, val schema: Int, val app: String, val device: String, val at: Long, val people: List<Card>, val closed: List<String> = emptyList())
/** What the phone that scanned the code proposes: who takes part, and who is one and the same person under two numbers. */
@Serializable data class Proposal(val people: List<String>, val same: Map<String, String> = emptyMap())
@Serializable private data class Known(val documents: Map<String, Long>, val hashes: Set<String>)
@Serializable private data class Parcel(val records: Snapshot, val undone: Map<String, Long>)
@Serializable private data class Answer(val ok: Boolean)

class OtherVersionException(val older: Boolean) : IOException("The two phones have different versions.")
class DeclinedException : IOException("The other phone said no.")
class NotReachedException : IOException("The other phone cannot be reached.")

/** One line of the list both phones look at before anything is sent. [twin] is somebody of the same name who is stored separately over there. */
data class Pairing(val here: Card?, val there: Card?, val closed: Boolean, val twin: Card? = null) { val card get() = here ?: there!!; val id get() = card.id }
data class SyncReport(val added: Int, val updated: Int, val arrived: List<String>, val changed: Set<String>, val files: Int, val otherFinished: Boolean)
data class Progress(val done: Int, val total: Int)

/** An open line to one other phone. Closing it is the only way to stop work that is waiting for the network. */
class Line(private val socket: Socket, val channel: Channel, val host: Boolean) : Closeable {
    /** People take their time, machines do not. */
    fun patience(seconds: Int) { socket.soTimeout = seconds * 1000 }
    override fun close() { runCatching { socket.close() } }
}

/** Waits for one phone that has seen the code. Whoever has not is turned away, and the waiting goes on. */
class Post(private val server: ServerSocket, val invitation: Invitation) : Closeable {
    fun accept(): Line {
        var strangers = 0
        while (true) {
            val s = server.accept(); s.soTimeout = 8_000; s.tcpNoDelay = true
            try { return Line(s, Link.meet(s.getInputStream().buffered(1 shl 16), s.getOutputStream(), invitation.secret, true), true) } catch (e: Exception) { runCatching { s.close() }; if (e !is IOException && e !is java.security.GeneralSecurityException || ++strangers > 20) throw e }
        }
    }
    override fun close() { runCatching { server.close() } }
}

@Singleton
class Sync @Inject constructor(@ApplicationContext private val context: Context, private val db: HealthDb, private val vault: FileVault, private val backup: Backup, private val index: Indexer, private val settings: Settings, private val reminders: Reminders, private val people: People, private val documents: Documents) {
    /** Addresses in the home network or the phone's own hotspot. Never the one of the mobile network. */
    fun addresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isPointToPoint && MOBILE.none { m -> it.name.startsWith(m) } }
            .flatMap { n -> n.inetAddresses.toList().filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress } }.filter(Invitation::home).distinct().take(6)
    }.getOrDefault(emptyList())

    fun open(hosts: List<String> = addresses()): Post { if (hosts.isEmpty()) throw NotReachedException(); val s = ServerSocket(0, 4); return Post(s, Invitation(hosts, s.localPort, VaultCrypto.randomBytes(Invitation.SECRET))) }

    /** Tries every address in the code. Wi-Fi is used even where the phone prefers mobile data, because a hotspot has no internet. */
    fun connect(i: Invitation): Line {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION") val wifi = cm.allNetworks.filter { n -> cm.getNetworkCapabilities(n)?.let { it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) } == true }
        for (h in i.hosts) for (n in wifi + null) {
            val s = Socket()
            try { n?.bindSocket(s); s.connect(InetSocketAddress(h, i.port), 3_500) } catch (_: IOException) { runCatching { s.close() }; continue }
            s.soTimeout = 8_000; s.tcpNoDelay = true
            try { return Line(s, Link.meet(s.getInputStream().buffered(1 shl 16), s.getOutputStream(), i.secret, false), false) } catch (e: Throwable) { runCatching { s.close() }; throw e }
        }
        throw NotReachedException()
    }

    suspend fun hello(who: Set<String>): Hello = with(db.dump()) {
        val a = people.current(); val docs = documents().groupingBy { it.profileId }.eachCount(); val labs = labs().filter { it.status != Verification.PENDING }.groupingBy { it.profileId }.eachCount(); val shown = a.visible.filter { it.id in who }
        val device = Global.getString(context.contentResolver, Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL
        Hello(schema = HealthDb.VERSION, app = BuildConfig.VERSION_NAME, device = device.take(60), at = System.currentTimeMillis(), people = shown.map { Card(it.id, it.name, it.hue, it.birthDay, docs[it.id] ?: 0, labs[it.id] ?: 0) }, closed = (a.everyone - shown.toSet()).map { it.id })
    }

    /** Both introduce themselves. Records have not been sent yet. */
    suspend fun greet(l: Line, mine: Hello): Hello { l.patience(20); val h = both(l, { tell(l, mine) }, { hear<Hello>(l) }); if (h.schema != mine.schema || h.format != mine.format) throw OtherVersionException(h.schema < mine.schema || h.format < mine.format); return h }

    fun pairs(mine: Hello, other: Hello): List<Pairing> {
        val there = other.people.associateBy { it.id }; val here = mine.people.associateBy { it.id }; val used = HashSet<String>()
        fun plain(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        val first = mine.people.map { p -> val t = there[p.id]; val twin = if (t != null || p.id in other.closed) null else other.people.firstOrNull { it.id !in here && it.id !in mine.closed && it.id !in used && plain(it.name) == plain(p.name) && (it.birthDay == null || p.birthDay == null || it.birthDay == p.birthDay) }?.also { used += it.id }; Pairing(p, t, p.id in other.closed, twin) }
        return first + other.people.filter { it.id !in here }.map { Pairing(null, it, it.id in mine.closed) }
    }

    fun propose(l: Line, p: Proposal) { tell(l, p); l.patience(300); if (!hear<Answer>(l).ok) throw DeclinedException() }
    fun proposal(l: Line): Proposal { l.patience(600); return hear(l) }
    fun answer(l: Line, ok: Boolean) = tell(l, Answer(ok))

    /**
     * The exchange itself. Both phones send and receive at the same time. Files come first and records are written in one step at the
     * end, so an interrupted sync leaves everything as it was. [mine] and [theirs] were said in the greeting.
     */
    suspend fun run(l: Line, p: Proposal, mine: Hello, theirs: Hello, progress: (Progress) -> Unit): SyncReport = withContext(Dispatchers.IO) {
        l.patience(60)
        // Of two numbers for one person both phones keep the smaller one, whoever proposed it.
        val pairs = if (l.host) p.same.entries.associate { it.value to it.key } else p.same; val local = mine.people.map { it.id }.toSet(); val far = theirs.people.map { it.id }.toSet()
        require(pairs.all { (a, b) -> a in local && b in far && b !in local && a !in far }); val here = pairs.entries.filter { it.value < it.key }.associate { it.key to it.value }; val there = pairs.entries.filter { it.key < it.value }.associate { it.value to it.key }
        val agreed = p.people.toSet() - mine.closed.toSet() - theirs.closed.toSet(); val out = agreed.filter { it in local }.toSet() + pairs.keys.filter { it in agreed || pairs[it] in agreed }; val expected = agreed.filter { it in far }.toSet() + pairs.filter { it.key in agreed || it.value in agreed }.values

        val all = Merge.only(backup.snapshot(), out); val meds = all.medications.map { it.id }.toSet()
        val known = both(l, { tell(l, Known(all.documents.associate { it.id to it.updatedAt }, all.documents.map { it.sha256 }.toSet())) }, { hear<Known>(l) })
        // The text of a document the other phone has already is not sent again.
        val fresh = all.documents.filter { d -> known.documents[d.id]?.let { it < d.updatedAt } ?: (d.sha256 !in known.hashes) }.map { it.id }.toSet()
        val present = all.doses.map { it.id }.toSet(); val undone = db.dump().gone().filter { it.id.substringBefore('|') in meds && it.id !in present }.associate { it.id to it.at }
        val parcel = both(l, { tell(l, Parcel(all.copy(pages = all.pages.filter { it.documentId in fresh }), undone)) }, { hear<Parcel>(l) })
        // Nothing but the agreed people is taken, whatever was sent.
        val got = SyncRules.rename(Merge.only(parcel.records, expected), there)

        val wanted = LinkedHashSet<String>(); val name = Regex("[0-9a-fA-F-]{36}")
        SyncRules.merge(SyncRules.rename(backup.snapshot(), here), got, db.dump().gone().associate { it.id to it.at }, parcel.undone) { if (name.matches(it)) wanted += it; it }
        val asked = both(l, { tell(l, wanted.toList()) }, { hear<List<String>>(l) }); val mayGo = all.files(); val total = wanted.size + asked.size; var done = 0; val names = HashMap<String, String>()
        fun step() = synchronized(names) { progress(Progress(++done, total)) }
        progress(Progress(0, total))
        try {
            both(l, { asked.forEach { f -> val have = f in mayGo && vault.exists(f); l.channel.send(byteArrayOf(if (have) 1 else 0)); if (have) l.channel.send().use { o -> vault.open(f).use { it.copyTo(o, 1 shl 16) } }; step() } },
                { wanted.forEach { f -> if (l.channel.receive(1).single() == 1.toByte()) names[f] = l.channel.receive().use { i -> vault.put(Documents.MAX_PDF) { o -> i.copyTo(o, 1 shl 16) } }.name; step() } })
            // Only when both have everything does either of them write.
            if (!both(l, { tell(l, Answer(true)) }, { hear<Answer>(l) }).ok) throw DeclinedException()
            val o = apply(here, got, parcel.undone, names)
            val other = runCatching { both(l, { tell(l, Answer(true)) }, { hear<Answer>(l) }).ok }.getOrDefault(false)
            settings.update { s -> s.copy(lastSync = System.currentTimeMillis(), quiet = s.quiet.map { here[it] ?: it }.toSet() + o.arrived, selected = s.selected?.let { here[it] ?: it }) }
            documents.forget(); reminders.reschedule(); documents.resume()
            SyncReport(o.report.added, o.report.updated, o.arrived, o.changed, names.size, other)
        } catch (e: Throwable) { withContext(NonCancellable) { val used = db.documents().usedFiles().toSet(); names.values.filter { it !in used }.forEach(vault::delete) }; throw e }
    }

    private suspend fun apply(rename: Map<String, String>, got: Snapshot, undone: Map<String, Long>, names: Map<String, String>): Outcome {
        val o = db.withTransaction {
            rename.forEach { (from, to) -> move(from, to) }
            val here = backup.snapshot(); val o = SyncRules.merge(here, got, db.dump().gone().associate { it.id to it.at }, undone) { names[it] }
            with(db.dump()) { dropDoses(o.undone); dropWaiting(o.settled); backup.put(o.write); written(o.write).chunked(500).forEach { back(it) }; back(o.undone) }
            index.rebuild(); o
        }
        val used = db.documents().usedFiles().toSet(); names.values.filter { it !in used }.forEach(vault::delete)
        return o
    }
    private fun written(s: Snapshot) = s.documents.map { it.id } + s.labs.map { it.id } + s.measurements.map { it.id } + s.medications.map { it.id } + s.doses.map { it.id } + s.doctors.map { it.id } + s.appointments.map { it.id } + s.vaccinations.map { it.id } + s.expenses.map { it.id } + s.policies.map { it.id } + s.claims.map { it.id } + s.events.map { it.id } + s.facts.map { it.id } + s.contacts.map { it.id }

    /** Gives a person the number they have on the other phone. */
    private suspend fun move(from: String, to: String) {
        val p = db.profiles().get(from) ?: return; val sql = db.openHelper.writableDatabase
        db.dump().putProfiles(listOf(p.copy(id = to)))
        listOf("fact", "contact", "document", "lab", "measurement", "medication", "appointment", "vaccination", "expense", "claim", "event", "emergency").forEach { sql.execSQL("UPDATE `$it` SET profileId = ? WHERE profileId = ?", arrayOf(to, from)) }
        db.dump().putPolicies(db.dump().policies().filter { from in it.profileIds }.map { x -> x.copy(profileIds = x.profileIds.map { if (it == from) to else it }) })
        db.profiles().delete(from)
    }

    private inline fun <reified T> tell(l: Line, x: T) = l.channel.send().use { AppJson.encodeToStream(x, it) }
    private inline fun <reified T> hear(l: Line): T = l.channel.receive().use { try { AppJson.decodeFromStream<T>(it) } catch (e: IllegalArgumentException) { throw IOException("Not understood", e) } }
    /** Sending and receiving at once. When one of them fails the line is closed, because the other would wait for ever. */
    private suspend fun <T> both(l: Line, send: suspend () -> Unit, receive: suspend () -> T): T = coroutineScope {
        fun <R> work(f: suspend () -> R) = async(Dispatchers.IO) { try { f() } catch (e: Throwable) { l.close(); throw e } }
        val s = work(send); val r = work(receive); s.await(); r.await()
    }
    private companion object { val MOBILE = listOf("rmnet", "ccmni", "pdp", "tun", "ppp", "v4-", "clat", "seth", "dummy", "r_rmnet") }
}
