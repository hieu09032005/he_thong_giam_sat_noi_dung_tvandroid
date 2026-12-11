package com.tvmonitoring.agent.data.repository

import com.tvmonitoring.agent.data.local.AgentIdentityStorage
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentIdentityRepositoryTest {
    @Test
    fun createsAndPersistsIdentityOnFirstLoad() = runBlocking {
        val storage = MemoryStorage()
        val id = AgentIdentityRepository(storage).load().getOrThrow().agentId

        assertEquals(id, storage.value)
        assertEquals(1, storage.writes.size)
    }

    @Test
    fun reusesStoredIdentityAcrossRepositoryInstances() = runBlocking {
        val storage = MemoryStorage()
        val initial = AgentIdentityRepository(storage).load().getOrThrow()

        assertEquals(initial, AgentIdentityRepository(storage).load().getOrThrow())
        assertEquals(1, storage.writes.size)
    }

    @Test
    fun createsCanonicalVersion4Uuid() = runBlocking {
        val id = AgentIdentityRepository(MemoryStorage()).load().getOrThrow().agentId
        val uuid = UUID.fromString(id)

        assertEquals(36, id.length)
        assertEquals(id, uuid.toString())
        assertEquals(4, uuid.version())
        assertEquals(2, uuid.variant())
    }

    @Test
    fun replacesMalformedWrongVersionAndWrongVariantIdentities() = runBlocking {
        val invalidIds = listOf(
            "invalid",
            "1-1-4000-8000-1",
            "f81d4fae-7dec-11d0-a765-00a0c91e6bf6",
            "f81d4fae-7dec-41d0-7765-00a0c91e6bf6",
        )
        for (invalidId in invalidIds) {
            val storage = MemoryStorage(value = invalidId)
            val id = AgentIdentityRepository(storage).load().getOrThrow().agentId

            assertNotEquals(invalidId, id)
            assertEquals(4, UUID.fromString(id).version())
            assertEquals(id, storage.value)
            assertEquals(1, storage.writes.size)
        }
    }

    @Test
    fun doesNotPublishValueLeftInMemoryByFailedWrite() = runBlocking {
        val storage = MemoryStorage(failWrites = true)
        val repository = AgentIdentityRepository(storage)

        val first = repository.load()
        assertNull(first.getOrNull())
        assertTrue(first.exceptionOrNull() is IOException)
        assertNull(repository.load().getOrNull())

        storage.failWrites = false
        val recovered = repository.load().getOrThrow().agentId
        assertEquals(listOf(recovered, recovered, recovered), storage.writes)
    }

    @Test
    fun readFailureDoesNotCreateIdentity() = runBlocking {
        val storage = MemoryStorage(failReads = true)
        val result = AgentIdentityRepository(storage).load()

        assertTrue(result.exceptionOrNull() is SecurityException)
        assertTrue(storage.writes.isEmpty())
    }

    @Test
    fun concurrentCallsShareOnePersistedIdentity() = runBlocking {
        val storage = MemoryStorage()
        val repository = AgentIdentityRepository(storage)
        val ids = List(24) {
            async(Dispatchers.Default) { repository.load().getOrThrow().agentId }
        }.awaitAll()

        assertEquals(1, ids.toSet().size)
        assertEquals(listOf(ids.first()), storage.writes)
    }

    private class MemoryStorage(
        var value: String? = null,
        var failWrites: Boolean = false,
        private val failReads: Boolean = false,
    ) : AgentIdentityStorage {
        val writes = mutableListOf<String>()

        override fun readAgentId(): String? {
            if (failReads) throw SecurityException("Storage unavailable")
            return value
        }

        override fun writeAgentId(agentId: String): Boolean {
            writes += agentId
            value = agentId
            return !failWrites
        }
    }
}
