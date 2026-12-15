// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../Machine.java.
package com.dccleaner.re2kt

// A Machine matches an input string of Unicode characters against an RE2 instance using a simple NFA.
// Called by RE2.doExecute.
internal class Machine {

    // A logical thread in the NFA.
    private class Thread(n: Int) {
        var cap: IntArray = IntArray(n)
        var inst: Inst? = null
    }

    // A queue is a 'sparse array' holding pending threads of execution.
    private class Queue(n: Int) {
        val denseThreads: Array<Thread?> = arrayOfNulls(n) // may contain stale Thread in slots >= size
        val densePcs: IntArray = IntArray(n) // may contain stale pc in slots >= size
        val sparse: IntArray = IntArray(n) // may contain stale but in-bounds values.
        var size = 0 // of prefix of |dense| that is logically populated

        fun contains(pc: Int): Boolean {
            val j = sparse[pc]
            return j < size && densePcs[j] == pc
        }

        fun isEmpty(): Boolean = size == 0

        fun add(pc: Int): Int {
            val j = size++
            sparse[pc] = j
            denseThreads[j] = null
            densePcs[j] = pc
            return j
        }

        fun clear() {
            size = 0
        }

        override fun toString(): String {
            val out = StringBuilder()
            out.append('{')
            for (i in 0 until size) {
                if (i != 0) {
                    out.append(", ")
                }
                out.append(densePcs[i])
            }
            out.append('}')
            return out.toString()
        }
    }

    // Corresponding compiled regexp.
    private var re2: RE2

    // Compiled program.
    private val prog: Prog

    // Two queues for runq, nextq.
    private val q0: Queue
    private val q1: Queue

    // pool of available threads. Really a stack:
    private var pool: Array<Thread?> = arrayOfNulls(10)
    private var poolSize = 0

    // Whether a match was found.
    private var matched = false

    // Capture information for the match.
    private var matchcap: IntArray
    private var ncap = 0

    // Pointer to form a linked stack for the pool of Machines. Not included in copy constructor.
    var next: Machine? = null

    /** Constructs a matching Machine for the specified RE2. */
    constructor(re2: RE2) {
        this.prog = re2.prog
        this.re2 = re2
        this.q0 = Queue(prog.numInst())
        this.q1 = Queue(prog.numInst())
        this.matchcap = IntArray(if (prog.numCap < 2) 2 else prog.numCap)
    }

    constructor(copy: Machine) {
        this.re2 = copy.re2
        this.prog = copy.prog
        this.q0 = copy.q0
        this.q1 = copy.q1
        this.pool = copy.pool
        this.poolSize = copy.poolSize
        this.matched = copy.matched
        this.matchcap = copy.matchcap
        this.ncap = copy.ncap
    }

    // init() reinitializes an existing Machine for re-use on a new input.
    fun init(ncap: Int) {
        // length change need new arrays
        this.ncap = ncap
        if (ncap > matchcap.size) {
            initNewCap(ncap)
        } else {
            resetCap(ncap)
        }
    }

    private fun resetCap(ncap: Int) {
        // same size just reset to 0
        for (i in 0 until poolSize) {
            val t = pool[i]!!
            t.cap.fill(0, 0, ncap)
        }
    }

    private fun initNewCap(ncap: Int) {
        for (i in 0 until poolSize) {
            val t = pool[i]!!
            t.cap = IntArray(ncap)
        }
        this.matchcap = IntArray(ncap)
    }

    fun submatches(): IntArray {
        if (ncap == 0) {
            return Utils.EMPTY_INTS
        }
        return matchcap.copyOf(ncap)
    }

    // alloc() allocates a new thread with the given instruction. It uses the free pool if possible.
    private fun alloc(inst: Inst): Thread {
        val t: Thread
        if (poolSize > 0) {
            poolSize--
            t = pool[poolSize]!!
        } else {
            t = Thread(matchcap.size)
        }
        t.inst = inst
        return t
    }

    // Frees all threads on the thread queue, returning them to the free pool.
    private fun free(queue: Queue) {
        free(queue, 0)
    }

    private fun free(queue: Queue, from: Int) {
        val numberOfThread = queue.size - from
        val requiredPoolLength = poolSize + numberOfThread
        if (pool.size < requiredPoolLength) {
            pool = pool.copyOf(maxOf(pool.size * 2, requiredPoolLength))
        }

        for (i in from until queue.size) {
            val t = queue.denseThreads[i]
            if (t != null) {
                pool[poolSize] = t
                poolSize++
            }
        }
        queue.clear()
    }

    // free() returns t to the free pool.
    private fun free(t: Thread) {
        if (pool.size <= poolSize) {
            pool = pool.copyOf(pool.size * 2)
        }
        pool[poolSize] = t
        poolSize++
    }

    // match() runs the machine over the input |in| starting at |pos| with the RE2 Anchor |anchor|.
    // It reports whether a match was found. If so, matchcap holds the submatch information.
    fun match(`in`: MachineInput, pos: Int, anchor: Int): Boolean {
        var pos = pos
        val startCond = re2.cond
        if (startCond == Utils.EMPTY_ALL) { // impossible
            return false
        }
        if ((anchor == RE2.ANCHOR_START || anchor == RE2.ANCHOR_BOTH) && pos != 0) {
            return false
        }
        matched = false
        matchcap.fill(-1, 0, prog.numCap)
        var runq = q0
        var nextq = q1
        var r = `in`.step(pos)
        var rune = r shr 3
        var width = r and 7
        var rune1 = -1
        var width1 = 0
        if (r != MachineInput.EOF) {
            r = `in`.step(pos + width)
            rune1 = r shr 3
            width1 = r and 7
        }
        var flag: Int // bitmask of EMPTY_* flags
        if (pos == 0) {
            flag = Utils.emptyOpContext(-1, rune)
        } else {
            flag = `in`.context(pos)
        }
        while (true) {
            if (runq.isEmpty()) {
                if ((startCond and Utils.EMPTY_BEGIN_TEXT) != 0 && pos != 0) {
                    // Anchored match, past beginning of text.
                    break
                }
                if (matched) {
                    // Have match; finished exploring alternatives.
                    break
                }
                if (re2.prefix.isNotEmpty() && rune1 != re2.prefixRune && `in`.canCheckPrefix()) {
                    // Match requires literal prefix; fast search for it.
                    val advance = `in`.index(re2, pos)
                    if (advance < 0) {
                        break
                    }
                    pos += advance
                    r = `in`.step(pos)
                    rune = r shr 3
                    width = r and 7
                    r = `in`.step(pos + width)
                    rune1 = r shr 3
                    width1 = r and 7
                }
            }
            if (!matched && (pos == 0 || anchor == RE2.UNANCHORED)) {
                // If we are anchoring at begin then only add threads that begin at |pos| = 0.
                if (ncap > 0) {
                    matchcap[0] = pos
                }
                add(runq, prog.start, pos, matchcap, flag, null)
            }
            val nextPos = pos + width
            flag = `in`.context(nextPos)
            step(runq, nextq, pos, nextPos, rune, flag, anchor, pos == `in`.endPos())
            if (width == 0) { // EOF
                break
            }
            if (ncap == 0 && matched) {
                // Found a match and not paying attention to where it is, so any match will do.
                break
            }
            pos += width
            rune = rune1
            width = width1
            if (rune != -1) {
                r = `in`.step(pos + width)
                rune1 = r shr 3
                width1 = r and 7
            }
            val tmpq = runq
            runq = nextq
            nextq = tmpq
        }
        free(nextq)
        return matched
    }

    // step() executes one step of the machine, running each of the threads on |runq| and appending new threads
    // to |nextq|. The step processes the rune |c| (which may be -1 for EOF), which starts at position |pos| and
    // ends at |nextPos|. |nextCond| gives the setting for the EMPTY_* flags after |c|.
    private fun step(
        runq: Queue,
        nextq: Queue,
        pos: Int,
        nextPos: Int,
        c: Int,
        nextCond: Int,
        anchor: Int,
        atEnd: Boolean
    ) {
        val longest = re2.longest
        var j = 0
        while (j < runq.size) {
            var t = runq.denseThreads[j]
            if (t == null) {
                ++j
                continue
            }
            if (longest && matched && ncap > 0 && matchcap[0] < t.cap[0]) {
                free(t)
                ++j
                continue
            }
            val i = t.inst!!
            var add = false
            when (i.op) {
                Inst.MATCH -> {
                    // Don't match if we anchor at both start and end and those expectations aren't met.
                    if (!(anchor == RE2.ANCHOR_BOTH && !atEnd)) {
                        if (ncap > 0 && (!longest || !matched || matchcap[1] < pos)) {
                            t.cap[1] = pos
                            t.cap.copyInto(matchcap, 0, 0, ncap)
                        }
                        if (!longest) {
                            free(runq, j + 1)
                        }
                        matched = true
                    }
                }
                Inst.RUNE -> add = i.matchRune(c)
                Inst.RUNE1 -> add = c == i.runes!![0]
                Inst.RUNE_ANY -> add = true
                Inst.RUNE_ANY_NOT_NL -> add = c != '\n'.code
                else -> throw IllegalStateException("bad inst")
            }
            if (add) {
                t = add(nextq, i.out, nextPos, t.cap, nextCond, t)
            }
            if (t != null) {
                free(t)
                runq.denseThreads[j] = null
            }
            ++j
        }
        runq.clear()
    }

    // add() adds an entry to |q| for |pc|, unless the |q| already has such an entry.  It also recursively adds an
    // entry for all instructions reachable from |pc| by following empty-width conditions satisfied by |cond|.
    // |pos| gives the current position in the input.  |cond| is a bitmask of EMPTY_* flags.
    private fun add(q: Queue, pc: Int, pos: Int, cap: IntArray, cond: Int, t: Thread?): Thread? {
        var t = t
        if (pc == 0) {
            return t
        }
        if (q.contains(pc)) {
            return t
        }
        val d = q.add(pc)
        val inst = prog.inst[pc]!!
        when (inst.op) {
            Inst.FAIL -> Unit // nothing
            Inst.ALT, Inst.ALT_MATCH -> {
                t = add(q, inst.out, pos, cap, cond, t)
                t = add(q, inst.arg, pos, cap, cond, t)
            }
            Inst.EMPTY_WIDTH -> if ((inst.arg and cond.inv()) == 0) {
                t = add(q, inst.out, pos, cap, cond, t)
            }
            Inst.NOP -> t = add(q, inst.out, pos, cap, cond, t)
            Inst.CAPTURE -> if (inst.arg < ncap) {
                val opos = cap[inst.arg]
                cap[inst.arg] = pos
                add(q, inst.out, pos, cap, cond, null)
                cap[inst.arg] = opos
            } else {
                t = add(q, inst.out, pos, cap, cond, t)
            }
            Inst.MATCH, Inst.RUNE, Inst.RUNE1, Inst.RUNE_ANY, Inst.RUNE_ANY_NOT_NL -> {
                if (t == null) {
                    t = alloc(inst)
                } else {
                    t.inst = inst
                }
                if (ncap > 0 && t.cap !== cap) {
                    cap.copyInto(t.cap, 0, 0, ncap)
                }
                q.denseThreads[d] = t
                t = null
            }
            else -> throw IllegalStateException("unhandled")
        }
        return t
    }
}
