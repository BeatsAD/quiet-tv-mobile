package home.quiet.mobile

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import home.quiet.mobile.personal.*
import home.quiet.mobile.data.SecretStore
import home.quiet.mobile.release.ApkInspector
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.json.JSONObject
import org.json.JSONArray
import java.io.*
import java.math.BigInteger
import java.net.InetAddress
import java.net.SocketException
import java.security.*
import java.security.spec.X509EncodedKeySpec
import java.util.*
import java.util.concurrent.*
import java.util.concurrent.atomic.*
import javax.net.ssl.*
import org.junit.Assert.*
import org.junit.Test

/** An HTTPS counterpart on the phone loopback. No TV or tailnet is contacted. */
class SettingsClientTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private class Peer : AutoCloseable {
        val identity = VerifiedServicePeer("a".repeat(64), 10, "127.0.0.1", "home.quiet.tv", 1010011, 257, "b".repeat(64), listOf("f".repeat(64)))
        val tvId = "fixture-tv-${UUID.randomUUID()}"; val session = "fixture-session-${UUID.randomUUID()}"; val bindingId = "fixture-binding-${UUID.randomUUID()}"
        val secret = ByteArray(32).also(SecureRandom()::nextBytes); val credential = ByteArray(32).also(SecureRandom()::nextBytes)
        val writes = AtomicInteger(); val requests = AtomicInteger(); val uploadRecorded = AtomicBoolean(); var wrongUid = false
        var adbIdentity: home.quiet.mobile.adb.AdbIdentity? = null
        var desktopWrongUser=false;var desktopUnsupported=false
        private var revision = 4L; private val settings = JSONObject().put("homeBlur", 0).put("homeBrightness", 100).put("wallpaper", "coast")
        private val results = mutableMapOf<String, JSONObject>(); private var revoked = false
        private var uploadBytes = 0L; private var uploadHash = ""; private var received = byteArrayOf()
        val uploadId = "fixture-upload-${UUID.randomUUID()}"; val assetId = "asset:fixture-${UUID.randomUUID()}"
        private val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pin = ApkInspector.sha256(key.public.encoded)
        private val certificate = JcaX509CertificateConverter().getCertificate(JcaX509v3CertificateBuilder(X500Name("CN=127.0.0.1"), BigInteger.ONE,
            Date(System.currentTimeMillis() - 60000), Date(System.currentTimeMillis() + 3600000), X500Name("CN=127.0.0.1"), key.public)
            .addExtension(Extension.subjectAlternativeName, false, GeneralNames(GeneralName(GeneralName.iPAddress, "127.0.0.1")))
            .build(JcaContentSignerBuilder("SHA256withRSA").build(key.private)))
        private val tls = SSLContext.getInstance("TLS").apply {
            val keys = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null); setKeyEntry("fixture", key.private, "fixture".toCharArray(), arrayOf(certificate)) }
            val manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, "fixture".toCharArray()) }
            init(manager.keyManagers, null, SecureRandom())
        }
        private val listener = tls.serverSocketFactory.createServerSocket(0, 1, InetAddress.getByName("127.0.0.1")) as SSLServerSocket
        val origin = "https://127.0.0.1:${listener.localPort}"
        private val executor = Executors.newSingleThreadExecutor(); private val failures = ConcurrentLinkedQueue<Throwable>()
        @Volatile private var closed = false
        init { executor.submit {
            while (!closed) {
                try { (listener.accept() as SSLSocket).use { socket -> socket.soTimeout = 5000; socket.tcpNoDelay = true; serve(socket) } }
                catch (_: SSLException) { /* the negative certificate test aborts before HTTP */ }
                catch (e: SocketException) { if (!closed) failures.add(e) }
                catch (e: Throwable) { failures.add(e); break }
            }
        } }
        fun offer() = JSONObject().put("kind", "quiettv-service-binding").put("protocol", 1).put("audience", "personal").put("expiresAt", System.currentTimeMillis() + 60000)
            .put("packageName", identity.packageName).put("uid", identity.uid).put("versionCode", identity.versionCode).put("fingerprintSha256", identity.fingerprintHash)
            .put("signerSha256", JSONArray(identity.signers)).put("origin", origin).put("tvId", tvId).put("sessionId", session).put("certificateSpkiSha256", pin)
            .put("oneTimeSecret", Base64.getEncoder().encodeToString(secret))
        fun binding(pinValue: String = pin) = ServiceBinding(identity, tvId, origin, pinValue, bindingId, "personal", setOf("settings.read", "settings.write", "media.read", "media.write"))
        private fun base(request: String) = JSONObject().put("protocol", 1).put("requestId", request).put("tvId", tvId).put("packageName", identity.packageName)
            .put("uid", identity.uid + if (wrongUid) 100000 else 0).put("versionCode", identity.versionCode).put("fingerprintSha256", identity.fingerprintHash)
            .put("signerSha256", JSONArray(identity.signers)).put("bindingId", bindingId)
        private fun snapshot(request: String) = base(request).put("revision", revision).put("settings", JSONObject(settings.toString())).put("saved", true)
        private fun serve(socket: SSLSocket) {
            socket.startHandshake(); val input = socket.inputStream; val first = line(input).split(' ')
            require(first.size >= 2); val method = first[0]; val path = first[1]
            val headers = mutableMapOf<String, String>()
            while (true) { val l = line(input); if (l.isEmpty()) break; headers[l.substringBefore(':').lowercase()] = l.substringAfter(':').trim() }
            val id = requireNotNull(headers["x-quiettv-request"])
            val target = JSONObject(String(Base64.getDecoder().decode(headers.getValue("x-quiettv-context"))))
            assertEquals(identity.uid, target.getInt("uid")); assertEquals(identity.packageName, target.getString("packageName"))
            val length = headers["content-length"]?.toInt() ?: 0; require(length in 0..524288)
            val bytes = ByteArray(length); DataInputStream(input).readFully(bytes)
            requests.incrementAndGet(); var status = 200; var body = base(id)
            if (path.endsWith("/bindings") && method == "POST") {
                assertEquals("Pairing " + Base64.getEncoder().encodeToString(secret), headers["authorization"])
                val j = JSONObject(String(bytes)); val public = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(j.getString("clientPublicKey"))))
                val scopes = PersonalWire.strings(j.getJSONArray("requestedScopes"), 8)
                val challenge = "quiettv-mobile-binding-v1\npersonal\n$session\n$tvId\n${identity.uid}\n${ApkInspector.sha256(public.encoded)}\n${scopes.sorted().joinToString(",")}\n$id".toByteArray()
                assertTrue(Signature.getInstance("SHA256withECDSA").run { initVerify(public); update(challenge); verify(Base64.getDecoder().decode(j.getString("clientProof"))) })
                status = 201; body.put("result", "BOUND").put("audience", "personal").put("grantedScopes", JSONArray(scopes.sorted())).put("credential", Base64.getEncoder().encodeToString(credential))
            } else {
                assertEquals("Bearer " + Base64.getEncoder().encodeToString(credential), headers["authorization"])
                if (revoked) { status = 401; body.put("applied", false) }
                else when {
                    path.endsWith("/desktop/status") && method=="GET" -> {
                        if(desktopUnsupported){status=404;body.put("result","UNSUPPORTED")}
                        else body.put("desktopSchema",1).put("deviceKey",identity.deviceKey).put("androidUser",if(desktopWrongUser)0 else identity.androidUser)
                            .put("configurationRevision","fixture-revision").put("route","guard").put("enabled",true).put("supportedRoutes",JSONArray(listOf("guard")))
                            .put("observedHome","vendor/.Home").put("effectiveHome","home.quiet.tv/.HomeActivity").put("originalEnabled",0).put("bootId",JSONObject.NULL)
                    }
                    method == "CONNECT" && path.endsWith("/remote/adb") -> {
                        socket.outputStream.write(("HTTP/1.1 101 Switching Protocols\r\nConnection: Upgrade\r\nUpgrade: quiettv-adb-v1\r\nX-QuietTV-Request: $id\r\nX-QuietTV-Binding: $bindingId\r\nX-QuietTV-TV: $tvId\r\nX-QuietTV-Context: ${headers.getValue("x-quiettv-context")}\r\n\r\n").toByteArray()); socket.outputStream.flush()
                        val packet = home.quiet.mobile.adb.AdbPacket.readFrom(input); assertEquals(home.quiet.mobile.adb.AdbPacket.CNXN,packet.command)
                        val challenge = ByteArray(20).also(SecureRandom()::nextBytes)
                        home.quiet.mobile.adb.AdbPacket(home.quiet.mobile.adb.AdbPacket.AUTH,1,0,challenge).writeTo(socket.outputStream)
                        val proof = home.quiet.mobile.adb.AdbPacket.readFrom(input); assertEquals(home.quiet.mobile.adb.AdbPacket.AUTH,proof.command); assertEquals(2,proof.arg0); assertArrayEquals(requireNotNull(adbIdentity).sign(challenge),proof.payload)
                        home.quiet.mobile.adb.AdbPacket(home.quiet.mobile.adb.AdbPacket.CNXN,0x01000000,4096,"device::\u0000".toByteArray()).writeTo(socket.outputStream)
                        return
                    }
                    path.endsWith("/capabilities") -> body.put("fields", JSONArray(listOf("homeBlur", "homeBrightness", "wallpaper"))).put("mediaKinds", JSONArray(listOf("image", "avatar"))).put("maximumMediaBytes", 1048576).put("mediaIds", JSONArray(listOf("coast", "mountains") + if (received.isNotEmpty()) listOf(assetId) else emptyList()))
                    path.endsWith("/settings") && method == "GET" -> body = snapshot(id)
                    path.endsWith("/settings") && method == "POST" -> {
                        val j = JSONObject(String(bytes)); val cached = results[id]
                        if (cached != null) body = JSONObject(cached.toString())
                        else if (j.getLong("baseRevision") != revision) { status = 409; body = snapshot(id).put("applied", false) }
                        else { val patch = j.getJSONObject("patch"); patch.keys().forEach { settings.put(it, patch.get(it)) }; revision++; writes.incrementAndGet(); body = snapshot(id).put("applied", true); results[id] = JSONObject(body.toString()) }
                    }
                    path.contains("/requests/") -> { val original = path.substringAfterLast('/'); body = JSONObject(requireNotNull(results[original]).toString()).put("requestId", id).put("originalRequestId", original) }
                    path.endsWith("/media/uploads") && method == "POST" -> {
                        val j = JSONObject(String(bytes)); uploadBytes = j.getLong("bytes"); uploadHash = j.getString("sha256"); status = 201; body.put("uploadId", uploadId)
                    }
                    path.endsWith("/media/uploads/$uploadId") && method == "PUT" -> {
                        assertTrue(uploadRecorded.get()); assertEquals(uploadBytes, bytes.size.toLong()); assertEquals(uploadHash, ApkInspector.sha256(bytes)); received = bytes
                        body.put("bytes", bytes.size).put("sha256", uploadHash)
                    }
                    path.endsWith("/media/uploads/$uploadId/commit") -> { assertNotNull(android.graphics.BitmapFactory.decodeByteArray(received, 0, received.size)); status = 201; body.put("committed", true).put("usable", true).put("bytes", uploadBytes).put("sha256", uploadHash).put("assetId", assetId) }
                    path.endsWith("/bindings/$bindingId") && method == "DELETE" -> { revoked = true; body.put("revoked", true) }
                    else -> throw AssertionError("Unexpected loopback route $method $path")
                }
            }
            val out = body.toString().toByteArray()
            socket.outputStream.write("HTTP/1.1 $status Result\r\nContent-Type: application/json\r\nContent-Length: ${out.size}\r\nConnection: close\r\n\r\n".toByteArray()); socket.outputStream.write(out); socket.outputStream.flush()
        }
        private fun line(input: InputStream): String {
            val b = ByteArrayOutputStream(); while (true) { val n = input.read(); require(n >= 0 && b.size() < 8192); if (n == 10) break; if (n != 13) b.write(n) }; return b.toString("UTF-8")
        }
        override fun close() { closed = true; listener.close(); executor.shutdownNow(); executor.awaitTermination(5, TimeUnit.SECONDS); failures.peek()?.let { throw AssertionError("Local counterpart failed", it) } }
    }
    @Test fun boundTlsSettingsRejectConflictsAndCommitOnlyVerifiedMedia() {
        val defaultFactory = HttpsURLConnection.getDefaultSSLSocketFactory()
        Peer().use { peer ->
            val offer = ServiceOffer.parse(peer.offer().toString(), peer.identity)
            val vault = SecretStore(context)
            val binding = SettingsClient.bind(offer, ClientIdentity(), vault, {}, {})
            assertTrue(offer.secret.all { it == 0.toByte() })
            assertEquals(peer.binding().credentialName, binding.credentialName)
            SettingsClient(binding, vault).use { client ->
                client.handshake(); assertEquals(4L, client.read().revision)
                val request = UUID.randomUUID().toString(); val patch = JSONObject().put("homeBlur", 35)
                assertEquals(5L, client.apply(request, 4, patch).revision)
                try { client.apply(UUID.randomUUID().toString(), 4, JSONObject().put("homeBrightness", 50)); fail("revision conflict") } catch (conflict: SettingsConflict) { assertEquals(5L, conflict.snapshot.revision) }
                assertEquals(1, peer.writes.get()); assertEquals(35, client.requestResult(request)!!.values.getInt("homeBlur"))
                val file = File(context.cacheDir, "material-fixture-${UUID.randomUUID()}.png")
                file.outputStream().use { Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
                assertEquals(peer.assetId, client.upload(file, "image", "image/png", {}, {}) { id -> assertEquals(peer.uploadId, id); peer.uploadRecorded.set(true) })
                client.revoke(); assertNull(vault.read(binding.credentialName))
                val before = peer.requests.get()
                try { client.read(); fail("revoked phone credential") } catch (_: SettingsRejected) { }
                assertEquals(before, peer.requests.get())
            }
        }
        assertSame(defaultFactory, HttpsURLConnection.getDefaultSSLSocketFactory())
    }
    @Test fun desktopReadRequiresItsOwnScopeAndVerifiesUserBeforeAcceptingTheRoute() {
        Peer().use { peer ->
            val vault=SecretStore(context);val binding=peer.binding();vault.put(binding.credentialName,peer.credential)
            SettingsClient(binding,vault).use { client -> assertTrue(runCatching{client.desktopStatus()}.exceptionOrNull() is SettingsRejected) }
            assertEquals(0,peer.requests.get())
            SettingsClient(binding.copy(scopes=binding.scopes+"desktop.read"),vault).use { client ->
                val status=client.desktopStatus()!!;assertEquals(home.quiet.mobile.desktop.DesktopRoute.GUARD,status.route)
                peer.desktopWrongUser=true;assertTrue(runCatching{client.desktopStatus()}.isFailure)
                peer.desktopUnsupported=true;assertNull(client.desktopStatus())
            }
            assertEquals(0,peer.writes.get())
        }
    }
    @Test fun desktopReadOptInIsIncludedInTheBindingProofAndRequiresAnExactGrant() {
        Peer().use { peer ->
            val vault=SecretStore(context)
            val offer=ServiceOffer.parse(peer.offer().toString(),peer.identity)
            val binding=SettingsClient.bindWithDesktopRead(offer,ClientIdentity(),vault,true,{}, {})
            assertTrue("desktop.read" in binding.scopes)
            SettingsClient(binding,vault).use { assertNotNull(it.desktopStatus()) }
            assertEquals(0,peer.writes.get())
        }
    }
    @Test fun wrongCertificateAndWrongUserAreRejectedBeforeAnySettingsWrite() {
        Peer().use { peer ->
            val vault = SecretStore(context); val wrong = peer.binding("0".repeat(64)); vault.put(wrong.credentialName, peer.credential)
            SettingsClient(wrong, vault).use { client -> try { client.handshake(); fail("pin mismatch") } catch (_: IOException) { } }
            assertEquals(0, peer.requests.get()); assertEquals(0, peer.writes.get())
            peer.wrongUid = true
            SettingsClient(peer.binding(), vault).use { client -> try { client.handshake(); fail("wrong user UID") } catch (_: IllegalArgumentException) { } }
            assertEquals(0, peer.writes.get())
        }
    }
    @Test fun cameraImageQrAndServiceOffersStayScopedToPeerAndAudience() {
        Peer().use { peer ->
            val raw = peer.offer().toString(); val matrix = QRCodeWriter().encode(raw, BarcodeFormat.QR_CODE, 700, 700)
            val bitmap = Bitmap.createBitmap(700, 700, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(700 * 700) { i -> if (matrix[i % 700, i / 700]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
            bitmap.setPixels(pixels, 0, 700, 0, 0, 700, 700)
            val directory = File(context.cacheDir, "qr_capture"); check(directory.isDirectory || directory.mkdirs())
            val file = File(directory, "fixture-${UUID.randomUUID()}.png"); file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val uri = FileProvider.getUriForFile(context, context.packageName + ".qrfiles", file)
            assertEquals(raw, QrDecoder.decode(context, uri))
            ServiceOffer.parse(raw, peer.identity).close()
            for (invalid in listOf(peer.offer().put("uid", peer.identity.uid + 100000), peer.offer().put("audience", "remote"), peer.offer().put("expiresAt", System.currentTimeMillis() - 1))) {
                try { ServiceOffer.parse(invalid.toString(), peer.identity); fail("Unscoped QR") } catch (_: IllegalArgumentException) { }
            }
            assertNotEquals(peer.binding().credentialName, peer.binding().copy(audience = "remote").credentialName)
            assertEquals(0, peer.requests.get())
        }
    }
    @Test fun keystoreSealingRejectsTamperingAndCredentialNameSubstitution() {
        val vault = SecretStore(context); val name = "fixture:${UUID.randomUUID()}"; val bytes = "test-only-credential".toByteArray()
        vault.put(name, bytes); assertArrayEquals(bytes, SecretStore(context).read(name))
        val source = File(context.filesDir, "sealed_credentials/${ApkInspector.sha256(name.toByteArray())}.bin")
        assertFalse(source.readBytes().toString(Charsets.ISO_8859_1).contains("test-only-credential"))
        val other = "fixture:${UUID.randomUUID()}"; val destination = File(context.filesDir, "sealed_credentials/${ApkInspector.sha256(other.toByteArray())}.bin")
        source.copyTo(destination)
        try { vault.read(other); fail("AAD name substitution") } catch (_: IOException) { }
        RandomAccessFile(source, "rw").use { file -> file.seek(file.length() - 1); val n = file.read(); file.seek(file.length() - 1); file.write(n xor 1) }
        try { vault.read(name); fail("tampered GCM tag") } catch (_: IOException) { }
    }
    @Test fun remoteSocketHttpAndTunnelRetainTlsIdentityAndIndependentAdbProof() {
        Peer().use { peer ->
            val dial: (String,Int)->java.net.Socket = { host,port -> java.net.Socket(host,port) }
            SettingsHttp(peer.origin,peer.pin,peer.identity,dial).use { http ->
                val reply = http.json("GET","/quiettv-mobile/v1/capabilities",peer.credential)
                assertEquals(200,reply.status); SettingsClient.verifyPeer(reply.json,reply.requestId,peer.identity,peer.tvId)
            }
            val service = peer.binding().copy(audience="remote",scopes=setOf("remote.read","remote.bridge"))
            peer.adbIdentity = home.quiet.mobile.adb.IdentityStore(context).load()
            SettingsHttp(peer.origin,peer.pin,peer.identity,dial).use { http ->
                home.quiet.mobile.adb.AdbClient(transport={http.openAdbTunnel(service,peer.credential,{})}).use { adb ->
                    adb.connect(home.quiet.mobile.adb.Endpoint("127.0.0.1",java.net.URI(peer.origin).port),requireNotNull(peer.adbIdentity)) { fail("Fixture expects an existing independent ADB signature") }
                }
            }
            assertEquals(0,peer.writes.get())
        }
    }
}
