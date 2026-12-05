package com.tajchert.trefoil.security

import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.SshHostKey

/** Saved machines and SSH host keys; one process-wide lock covers every instance. */
interface EnvironmentStore {
    /** The saved machines; a successful read also becomes [lastKnown]. */
    fun read(): List<SavedEnvironment>
    fun readHostKeys(): List<SshHostKey>
    fun writeHostKeys(keys: List<SshHostKey>)
    /** Replaces the saved machines (and, once written, [lastKnown]); read-modify-write callers do it inside [locked]. */
    fun write(environments: List<SavedEnvironment>)
    /**
     * The machine list last read from or written to this vault by any caller in this process, or null while it has never
     * been readable; read it inside [locked].
     */
    val lastKnown: List<SavedEnvironment>?
    /** Runs [block] under the process-wide lock that every instance's machine writes take. */
    fun <T> locked(block: () -> T): T
    /** Atomic read-modify-write of the saved machines; a failed read fails the update and nothing is written. */
    fun update(transform: (List<SavedEnvironment>) -> List<SavedEnvironment>) = locked {
        val current = read()
        val next = transform(current)
        if (next != current) write(next)
    }
}
