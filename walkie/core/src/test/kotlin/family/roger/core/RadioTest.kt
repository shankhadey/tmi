package family.roger.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

private fun SimNode.sees(vararg others: SimNode) =
    assertEquals(others.map { it.id }.sorted(), radio.peers.map { it.id })

private fun SimNode.assertIdle() {
    assertFalse("talking", radio.isTalking)
    assertFalse("receiving", radio.isReceiving)
}

private fun pair(net: SimNetwork): Pair<SimNode, SimNode> {
    val a = net.node(1)
    val b = net.node(2)
    net.run(3_000)
    a.sees(b)
    b.sees(a)
    return a to b
}

private fun assertHeardExactly(node: SimNode, frames: Int) {
    val heard = node.heard()
    assertEquals(frames, heard.size)
    heard.forEachIndexed { i, frame -> assertArrayEquals("frame $i", testFrame(i), frame) }
}

class DiscoveryTest {
    @Test fun findsPeerOnCleanNetwork() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        assertEquals(listOf(Peer(2, 2)), a.peers)
        assertEquals(listOf(Peer(1, 1)), b.peers)
    }

    @Test fun findsPeerDespiteHeavyLoss() {
        repeat(20) { seed ->
            val net = SimNetwork(seed).apply { loss = 0.3 }
            val a = net.node(1)
            val b = net.node(2)
            net.run(15_000)
            a.sees(b)
            b.sees(a)
        }
    }

    @Test fun findsPeerWhenOnlyOneDirectionOfBroadcastWorks() {
        val net = SimNetwork()
        val a = net.node(1, start = false)
        val b = net.node(2, start = false)
        net.broadcastBlocked += a to b
        net.run(3_000)
        a.sees(b)
        b.sees(a)
    }

    @Test fun reconnectsAfterPeerRestarts() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        b.powered = false
        net.run(1_000)
        val restarted = net.node(2)
        net.run(1_000)
        a.sees(restarted)
        restarted.sees(a)
        assertEquals(TalkStart.OK, a.talk(20))
        net.run(2_000)
        assertHeardExactly(restarted, 20)
    }

    @Test fun expiresAndReconnectsAroundAnOutage() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        net.setLink(a, b, up = false)
        net.run(7_000)
        a.sees(b)
        net.run(23_000)
        a.sees()
        b.sees()
        assertTrue(a.peers.isEmpty())
        net.setLink(a, b, up = true)
        net.run(3_000)
        a.sees(b)
        b.sees(a)
    }

    @Test fun byeRemovesPeerAtOnce() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        b.radio.close()
        b.powered = false
        net.run(100)
        a.sees()
        assertTrue(a.peers.isEmpty())
    }

    @Test fun avatarChangeReachesPeers() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        a.radio.avatar = 200
        net.run(100)
        assertEquals(listOf(Peer(1, 200)), b.peers)
    }

    @Test fun networkChangedAnnouncesImmediately() {
        val net = SimNetwork()
        val a = net.node(1)
        net.run(100)
        val b = net.node(2, start = false)
        a.radio.networkChanged()
        net.run(50)
        b.sees(a)
    }
}

class TalkTest {
    @Test fun cleanNetworkIsBitExact() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        assertEquals(TalkStart.OK, a.talk(100))
        net.run(3_000)
        assertHeardExactly(b, 100)
        assertEquals(listOf(Peer(1, 1)), b.incomingTalks)
        assertEquals(1, b.finishedTalks)
        a.assertIdle()
        b.assertIdle()
        assertNull(b.radio.nextPlaybackFrame())
    }

    @Test fun badNetworkKeepsDuration() {
        repeat(10) { seed ->
            val net = SimNetwork(seed)
            val (a, b) = pair(net)
            net.loss = 0.1
            net.jitterMs = 120
            net.duplication = 0.05
            net.reordering = 0.05
            assertEquals(TalkStart.OK, a.talk(150))
            net.run(6_000)
            assertEquals("seed $seed", 1, b.finishedTalks)
            assertEquals("seed $seed", 1, b.incomingTalks.size)
            assertTrue("seed $seed: ${b.heard().size}", b.heard().size in 135..165)
            b.assertIdle()
        }
    }

    @Test fun losingEveryEndStillFinishes() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        net.drop = { it.packet?.body is Body.End }
        a.talk(50)
        net.run(3_000)
        // Without END the underrun after the last frame is concealed like any other missing frame.
        val heard = b.heard()
        assertEquals(51, heard.size)
        repeat(50) { assertArrayEquals(testFrame(it), heard[it]) }
        assertEquals(testFrame(49)[0] / 2, heard[50][0].toInt())
        assertEquals(1, b.finishedTalks)
        b.assertIdle()
    }

    @Test fun shortTalkPlaysWithOrWithoutEnd() {
        for (loseEnd in listOf(false, true)) {
            val net = SimNetwork()
            val (a, b) = pair(net)
            net.drop = { loseEnd && it.packet?.body is Body.End }
            a.talk(3)
            net.run(2_000)
            assertHeardExactly(b, 3)
            assertEquals(1, b.finishedTalks)
        }
    }

    @Test fun delaySpikeDoesNotSilenceTheRestOfTheTalk() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        a.talk(100)
        net.run(500)
        net.delayMs = 400
        net.run(2_000)
        net.run(2_000)
        assertEquals(100, b.heard().count { !it.isSilence() && it[1] - it[0] == 1 })
    }

    @Test fun repeatedTalksBothWays() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        repeat(3) {
            for ((from, to) in listOf(a to b, b to a)) {
                to.played.clear()
                assertEquals(TalkStart.OK, from.talk(20))
                net.run(1_000)
                assertHeardExactly(to, 20)
            }
        }
    }

    @Test fun simultaneousTalkHasExactlyOneWinner() {
        repeat(10) { seed ->
            val net = SimNetwork(seed)
            val (a, b) = pair(net)
            net.jitterMs = 40
            val first = if (seed % 2 == 0) a else b
            val second = if (first === a) b else a
            assertEquals(TalkStart.OK, first.talk(100))
            assertEquals(TalkStart.OK, second.talk(100))
            net.run(4_000)
            assertEquals("lower id is never cut", 0, a.cuts)
            assertEquals(1, b.cuts)
            assertEquals(0, a.incomingTalks.size)
            assertEquals(1, b.incomingTalks.size)
            assertTrue(a.played.isEmpty())
            a.assertIdle()
            b.assertIdle()
            assertEquals(TalkStart.OK, b.talk(10))
            net.run(1_000)
            assertEquals(1, a.incomingTalks.size)
        }
    }

    @Test fun busyAndNoPeer() {
        val net = SimNetwork()
        val alone = net.node(9)
        assertEquals(TalkStart.NO_PEER, alone.radio.startTalk())
        assertFalse(alone.radio.sendSound(Sounds.RING))
        alone.powered = false
        val (a, b) = pair(net)
        a.talk(50)
        net.run(200)
        assertTrue(b.radio.isReceiving)
        assertEquals(TalkStart.BUSY, b.radio.startTalk())
    }

    @Test fun talkIsCutAfterSixtySeconds() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        a.talk(4_000)
        net.run(59_900)
        assertTrue(a.radio.isTalking)
        assertEquals(0, a.cuts)
        net.run(2_000)
        assertEquals(1, a.cuts)
        a.assertIdle()
        b.assertIdle()
        assertEquals(1, b.finishedTalks)
    }

    @Test fun receiverThatNeverPullsIsNotStuck() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        b.autoPlay = false
        a.talk(100)
        net.run(1_000)
        assertTrue(b.radio.isReceiving)
        net.run(2_000)
        assertFalse(b.radio.isReceiving)
        assertNull(b.radio.nextPlaybackFrame())
        assertEquals(TalkStart.OK, b.radio.startTalk())
    }

    @Test fun thirdTalkerIsIgnored() {
        val net = SimNetwork()
        val c = net.node(1)
        val b = net.node(2)
        val d = net.node(3)
        net.run(3_000)
        c.sees(b, d)
        // d cannot hear b, so it is able to start talking over it.
        net.blocked += b to d
        b.talk(100)
        net.run(300)
        assertEquals(TalkStart.OK, d.talk(30))
        net.run(3_000)
        assertEquals(listOf(Peer(2, 2)), c.incomingTalks)
        assertHeardExactly(c, 100)
    }

    @Test fun losingThePeerMidTalkEndsBothSides() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        a.talk(2_000)
        net.run(500)
        b.radio.close()
        b.powered = false
        net.run(100)
        assertEquals(1, a.cuts)
        a.assertIdle()

        val c = net.node(3)
        net.run(3_000)
        c.talk(2_000)
        net.run(500)
        assertTrue(a.radio.isReceiving)
        c.radio.close()
        net.run(100)
        assertFalse(a.radio.isReceiving)
        assertNull(a.radio.nextPlaybackFrame())
    }

    @Test fun latePacketsDoNotRestartAFinishedTalk() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        val held = mutableListOf<Sent>()
        net.drop = { sent ->
            val voice = sent.packet?.body as? Body.Voice
            (voice != null && voice.seq == 19).also { if (it) held += sent }
        }
        a.talk(20)
        net.run(1_500)
        assertFalse(b.radio.isReceiving)
        held.forEach { net.inject(it) }
        assertFalse(b.radio.isReceiving)
        assertEquals(1, b.incomingTalks.size)
    }

    @Test fun soundArrivesExactlyOnce() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        net.duplication = 1.0
        assertTrue(a.radio.sendSound(Sounds.QUACK))
        net.run(200)
        assertEquals(listOf(Sounds.QUACK), b.sounds)
        assertTrue(a.radio.sendSound(Sounds.QUACK))
        net.run(200)
        assertEquals(listOf(Sounds.QUACK, Sounds.QUACK), b.sounds)
        assertFalse(a.radio.sendSound(Sounds.SENDABLE))
    }
}

class SecurityTest {
    @Test fun wrongCodeFindsNothing() {
        val net = SimNetwork()
        val a = net.node(1)
        val b = net.node(2, otherKey)
        net.run(10_000)
        a.sees()
        b.sees()
        assertEquals(TalkStart.NO_PEER, a.talk(10))
        net.log.filter { it.from === a }.forEach { net.inject(it, b) }
        assertEquals(0, b.events)
    }

    @Test fun derivedKeyDependsOnTheCode() {
        val code = listOf(0, 1, 2, 3, 4, 5)
        val key = ChannelKey.derive(code)
        assertArrayEquals(key.raw, ChannelKey.derive(code).raw)
        assertFalse(key.raw.contentEquals(ChannelKey.derive(listOf(0, 1, 2, 3, 4, 6)).raw))
        assertEquals("hi", String(ChannelKey.fromBytes(key.raw).open(key.seal("hi".toByteArray()))!!))
    }

    @Test fun anyBitFlipIsRejected() {
        val sealed = testKey.seal(ByteArray(40) { it.toByte() })
        assertEquals(40, testKey.open(sealed)!!.size)
        for (i in sealed.indices) for (bit in 0..7) {
            val bad = sealed.copyOf()
            bad[i] = (bad[i].toInt() xor (1 shl bit)).toByte()
            assertNull("byte $i bit $bit", testKey.open(bad))
        }
        for (length in sealed.indices) assertNull(testKey.open(sealed.copyOf(length)))
    }

    @Test fun recordedTrafficDoesNothingInTheSameSession() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        a.talk(20)
        a.radio.sendSound(Sounds.LASER)
        net.run(1_500)
        val recording = net.log.filter { it.from === a }
        val events = b.events
        recording.forEach { net.inject(it) }
        assertEquals(events, b.events)
        assertFalse(b.radio.isReceiving)

        // Even once b has forgotten the peer, its old HELLOs cannot bring it back.
        a.powered = false
        net.run(12_000)
        b.sees()
        recording.forEach { net.inject(it) }
        b.sees()
        assertEquals(events, b.events)
    }

    @Test fun recordedTrafficDoesNothingAfterARestart() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        a.talk(20)
        a.radio.sendSound(Sounds.LASER)
        net.run(1_500)
        val recording = net.log.filter { it.from === a }
        a.powered = false
        b.powered = false
        val fresh = net.node(2)
        recording.forEach { net.inject(it, fresh) }
        net.run(100)
        fresh.sees()
        assertEquals(0, fresh.events)
    }

    @Test fun garbageNeverThrows() {
        val net = SimNetwork()
        val (a, b) = pair(net)
        val random = Random(7)
        val real = net.log.map { it.bytes }
        repeat(5_000) { i ->
            val data = when (i % 3) {
                0 -> random.nextBytes(random.nextInt(800))
                1 -> byteArrayOf('R'.code.toByte(), 'G'.code.toByte(), 1) + random.nextBytes(random.nextInt(100))
                else -> real[i % real.size].copyOf(random.nextInt(800))
            }
            b.radio.onDatagram(data, data.size, a.address)
            // Correctly sealed but malformed plaintext must be harmless too.
            val sealed = testKey.seal(random.nextBytes(random.nextInt(700)))
            b.radio.onDatagram(sealed, sealed.size, a.address)
        }
        b.radio.onDatagram(ByteArray(4), 100, a.address)
        b.radio.onDatagram(ByteArray(4), -1, a.address)
        b.sees(a)
        assertEquals(0, b.events)
    }
}

class ThreadingTest {
    @Test(timeout = 15_000) fun hammeringFromManyThreadsDoesNotDeadlock() {
        val radios = arrayOfNulls<Radio>(2)
        val addresses = List(2) { java.net.InetSocketAddress.createUnresolved("t$it", 1) }
        fun create(i: Int): Radio {
            // Synchronous delivery: any lock held while sending would deadlock the pair.
            val transport = object : Transport {
                override fun send(data: ByteArray, to: java.net.InetSocketAddress) {
                    radios[1 - i]!!.onDatagram(data, data.size, addresses[i])
                }
                override fun broadcast(data: ByteArray) = send(data, addresses[1 - i])
            }
            val listener = object : RadioListener {
                fun poke() {
                    radios[i]!!.peers
                    radios[i]!!.isReceiving
                    radios[1 - i]!!.isTalking
                }
                override fun onPeersChanged(peers: List<Peer>) = poke()
                override fun onIncomingTalk(from: Peer) = poke()
                override fun onIncomingSound(from: Peer, sound: Int) = poke()
                override fun onTalkCut() = poke()
            }
            return Radio(i + 1L, 0, testKey, transport, listener, { System.nanoTime() / 1_000_000 })
        }
        radios[0] = create(0)
        radios[1] = create(1)
        radios.forEach { it!!.start() }

        val failures = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
        val threads = radios.map { it!! }.flatMap { radio ->
            listOf<(Int) -> Unit>(
                { n -> radio.startTalk(); radio.sendFrame(testFrame(n)); if (n % 7 == 0) radio.endTalk() },
                { _ -> radio.nextPlaybackFrame() },
                { n -> radio.tick(); if (n % 50 == 0) radio.networkChanged() },
                { n -> radio.sendSound(n % Sounds.SENDABLE); radio.avatar = n % 4 },
            ).map { work ->
                Thread { runCatching { repeat(500) { work(it) } }.onFailure { failures += it } }
                    .apply { isDaemon = true }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join(10_000) }
        assertTrue("deadlock", threads.none { it.isAlive })
        assertTrue(failures.joinToString(), failures.isEmpty())
    }
}
