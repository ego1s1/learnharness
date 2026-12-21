package dev.learnharness.android.session

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The graph canvas's force-settled layout (parity row 19, the desktop's
 * `src/core/layout.ts` brought to the phone).
 *
 * [graphLayout] (GraphLayout.kt) keeps the *structure* the desktop's d3-force
 * simulation encodes and drops the simulation: a deterministic layered layout.
 * This file adds the simulation itself, as a pure Kotlin port, and returns the
 * SAME [GraphLayout] shape, so a caller can swap one for the other and the
 * canvas keeps drawing normalized `0..1` centers. The layered layout stays
 * untouched as the fallback: an empty graph returns its (empty) result
 * verbatim, and every placed node keeps the layered projection's [layer] and
 * [isolated] metadata - only `x`/`y` come from the settle.
 *
 * ## What is mirrored from the desktop force set
 *
 * The desktop's one force set (`createGraphSimulation`) is:
 *
 * - **link springs** along the drawn edges, rest length `LINK_DISTANCE` (40
 *   world units), stiffness `1/min(degree)` per link, with d3's bias split of
 *   the correction between the two endpoints;
 * - **many-body repulsion**, `CHARGE_STRENGTH` (-240);
 * - **center gravity** (`forceX`/`forceY`), strength `BOOTSTRAP_GRAVITY`
 *   (0.2) on a first settle with no previous positions, centered on the
 *   anchored core's centroid - `(0, 0)` here because there is no positions
 *   ledger on this slice;
 * - d3's defaults: `alphaDecay` 0.0228, `velocityDecay` 0.4;
 * - a **fixed tick budget**: `incrementalLayout` settles for 300 ticks
 *   (`ticks = options.ticks ?? 300`), so the same 300 here.
 *
 * The bootstrap seeds are mirrored exactly too: the desktop scatters a node
 * at `(rand - 0.5) * 100` on both axes with `seededRandom(id)`
 * (`src/core/question-core.ts`: FNV-1a over the id's UTF-16 code units, then
 * mulberry32). [SeededRandom] is that stream, bit for bit, so the same id
 * starts at the same point on both platforms - and nothing in the settle is
 * random without a seed derived from node ids.
 *
 * ## Deliberate differences (documented, not accidental)
 *
 * - **Exact pairwise repulsion with a cutoff** ([FORCE_DISTANCE_MAX], 500
 *   world units) instead of d3's Barnes-Hut approximation (theta 0.9) with an
 *   unbounded `distanceMax`. Same `charge * alpha / distance` per pair, but
 *   no far-field grouping and no long-range tail. The cutoff is required to
 *   keep the O(n^2) pass honest; the desktop leaves `distanceMax` at
 *   Infinity.
 * - **Isolated nodes sit on a deterministic ring** instead of joining the
 *   bootstrap scatter: they have no chain to settle against. The ring radius
 *   follows the desktop's rim rule (mean connected radius x 1.7 + 4), the
 *   ring center is the connected core's centroid, and the angle is evenly
 *   spaced in id order (the desktop seeds a random angle per id). With no
 *   connected core the radius grows with the node count instead.
 * - **Deterministic jiggle**: d3 nudges coincident points with `Math.random`;
 *   here the nudge is a fixed tiny offset indexed by the (deterministically
 *   sorted) node/link order.
 * - **Aspect-preserving normalization**: the settled world positions are
 *   uniformly scaled and centered into `0..1` with a fixed margin, so a ring
 *   stays a ring and relative distances survive. The layered layout, by
 *   contrast, normalizes each axis independently.
 *
 * Pure data in, pure data out: no Compose, no coroutines, no clock.
 */

/** Link spring rest length in world units (`LINK_DISTANCE`, layout.ts). */
const val FORCE_LINK_DISTANCE: Float = 40f

/** Many-body repulsion strength (`CHARGE_STRENGTH`, layout.ts). */
const val FORCE_CHARGE_STRENGTH: Float = -240f

/**
 * Center gravity strength (`BOOTSTRAP_GRAVITY`, layout.ts): the first settle
 * has no positions ledger to anchor to, so the loose components are pulled
 * toward the origin.
 */
const val FORCE_GRAVITY_STRENGTH: Float = 0.2f

/** Alpha decay per tick (d3's default, the value layout.ts passes). */
const val FORCE_ALPHA_DECAY: Float = 0.0228f

/** Velocity damping per tick (d3's default, the value layout.ts passes). */
const val FORCE_VELOCITY_DECAY: Float = 0.4f

/** Settle tick budget (`incrementalLayout`'s default of 300). */
const val FORCE_ITERATIONS: Int = 300

/**
 * Repulsion cutoff in world units. d3 defaults `distanceMax` to Infinity;
 * the phone runs the exact O(n^2) pairwise sum, so it truncates at 500 world
 * units (12.5 link lengths) - far past where `1/d` repulsion still moves the
 * layout, and cheap to skip.
 */
const val FORCE_DISTANCE_MAX: Float = 500f

/** d3's `distanceMin`: repulsion stops growing below this distance. */
private const val FORCE_DISTANCE_MIN_SQUARED: Double = 1.0

/** World-space spacing between neighboring isolated nodes on the ring. */
private const val RING_SPACING: Double = 20.0

/** The desktop rim rule (`incrementalLayout`): mean radius x 1.7, plus 4. */
private const val RING_RIM_SCALE: Double = 1.7
private const val RING_RIM_PADDING: Double = 4.0

/** Margin kept on every side of the normalized unit square. */
private const val NORMALIZED_MARGIN: Double = 0.05

/** Tunables for [graphForceLayout]; the defaults are the desktop's force set. */
data class ForceLayoutOptions(
    /** Settle ticks; each tick applies one alpha step of every force. */
    val iterations: Int = FORCE_ITERATIONS,
    /** Link rest length in world units. */
    val linkDistance: Float = FORCE_LINK_DISTANCE,
    /** Many-body repulsion (negative pushes apart). */
    val chargeStrength: Float = FORCE_CHARGE_STRENGTH,
    /** Center gravity strength. */
    val gravityStrength: Float = FORCE_GRAVITY_STRENGTH,
    /** Alpha decay per tick. */
    val alphaDecay: Float = FORCE_ALPHA_DECAY,
    /** Velocity damping per tick. */
    val velocityDecay: Float = FORCE_VELOCITY_DECAY,
    /** Repulsion cutoff in world units. */
    val distanceMax: Float = FORCE_DISTANCE_MAX,
)

/**
 * Lays out [nodes] and [chains] with the force settle, normalized to `0..1`.
 *
 * The layered [graphLayout] projection runs first and supplies membership,
 * draw order and the `layer`/`isolated` metadata; the settle replaces its
 * coordinates. Isolated propositions are placed on a ring around the settled
 * core instead of being simulated (they have no chain to settle against).
 */
fun graphForceLayout(
    nodes: List<GraphNodeSummary>,
    chains: List<GraphChainSummary>,
    options: ForceLayoutOptions = ForceLayoutOptions(),
): GraphLayout {
    val layered = graphLayout(nodes, chains)
    if (layered.nodes.isEmpty()) return layered

    val known = layered.nodes.mapTo(HashSet()) { it.id }
    // Directed premise -> conclusion edges, the drawn arrows. Self-loops are
    // skipped: in d3 a self link has bias 0.5 and cancels itself exactly.
    val edges = ArrayList<Pair<String, String>>()
    for (chain in chains) {
        for (premise in chain.premises) {
            if (premise.id == chain.conclusion.id) continue
            if (premise.id !in known || chain.conclusion.id !in known) continue
            edges += premise.id to chain.conclusion.id
        }
    }

    val isolatedIds = layered.nodes.filter { it.isolated }.map { it.id }.sorted()
    val isolatedSet = isolatedIds.toHashSet()
    // Sorted ids make the accumulation order (and the jiggle index) depend on
    // the graph, never on the caller's input order.
    val connectedIds = layered.nodes.map { it.id }.filter { it !in isolatedSet }.sorted()

    val settled = settleConnected(connectedIds, edges, options)
    val positions = LinkedHashMap<String, Pair<Double, Double>>(settled.size + isolatedIds.size)
    for (node in settled) positions[node.id] = node.x to node.y
    positions.putAll(placeIsolated(isolatedIds, settled))

    val normalized = normalize(positions)
    return GraphLayout(
        layered.nodes.map { node ->
            val point = normalized.getValue(node.id)
            node.copy(x = point.first, y = point.second)
        },
    )
}

/** [graphForceLayout] over a ready snapshot (the screen's shape). */
fun graphForceLayout(
    ready: GraphListStatus.Ready,
    options: ForceLayoutOptions = ForceLayoutOptions(),
): GraphLayout = graphForceLayout(ready.nodes, ready.chains, options)

// ─── the settle ────────────────────────────────────────────────────────────

/** A node the simulation mutates (d3's x/y/vx/vy; no pinning on this slice). */
private class ForceNode(val id: String, var x: Double, var y: Double) {
    var vx: Double = 0.0
    var vy: Double = 0.0
}

/** One spring, with d3's per-link rest length, stiffness and bias. */
private class ForceLink(
    val source: Int,
    val target: Int,
    val distance: Double,
    val strength: Double,
    val bias: Double,
)

/**
 * Seeds and settles the connected propositions, returning the simulated
 * nodes in id order.
 */
private fun settleConnected(
    ids: List<String>,
    edges: List<Pair<String, String>>,
    options: ForceLayoutOptions,
): List<ForceNode> {
    if (ids.isEmpty()) return emptyList()
    val index = ids.withIndex().associate { (position, id) -> id to position }
    val nodes = ids.map { id ->
        val (x, y) = seededScatter(id)
        ForceNode(id, x, y)
    }

    val degree = HashMap<String, Int>()
    for ((from, to) in edges) {
        degree[from] = (degree[from] ?: 0) + 1
        degree[to] = (degree[to] ?: 0) + 1
    }
    val links = edges.mapNotNull { (from, to) ->
        val source = index[from] ?: return@mapNotNull null
        val target = index[to] ?: return@mapNotNull null
        val sourceDegree = degree[from] ?: 1
        val targetDegree = degree[to] ?: 1
        ForceLink(
            source = source,
            target = target,
            distance = options.linkDistance.toDouble(),
            // d3's default spring stiffness: 1 / min(degree).
            strength = 1.0 / min(sourceDegree, targetDegree).toDouble(),
            // d3 splits the correction by relative degree.
            bias = sourceDegree.toDouble() / (sourceDegree + targetDegree).toDouble(),
        )
    }.sortedWith(compareBy({ ids[it.source] }, { ids[it.target] }))

    settle(nodes, links, options)
    return nodes
}

/** d3's tick loop: alpha step, forces, velocity damping, integrate. */
private fun settle(nodes: List<ForceNode>, links: List<ForceLink>, options: ForceLayoutOptions) {
    if (nodes.isEmpty()) return
    var alpha = 1.0
    val alphaDecay = options.alphaDecay.toDouble()
    val velocityDecay = options.velocityDecay.toDouble()
    val charge = options.chargeStrength.toDouble()
    val gravity = options.gravityStrength.toDouble()
    val distanceMaxSquared = options.distanceMax.toDouble().let { it * it }
    repeat(options.iterations.coerceAtLeast(0)) {
        alpha += (0.0 - alpha) * alphaDecay
        applyLinks(nodes, links, alpha)
        applyCharge(nodes, charge, alpha, distanceMaxSquared)
        applyGravity(nodes, gravity, alpha)
        integrate(nodes, velocityDecay)
    }
}

/** forceLink: Hooke springs over `(length - rest) * alpha * strength`. */
private fun applyLinks(nodes: List<ForceNode>, links: List<ForceLink>, alpha: Double) {
    links.forEachIndexed { order, link ->
        val source = nodes[link.source]
        val target = nodes[link.target]
        var dx = target.x + target.vx - source.x - source.vx
        var dy = target.y + target.vy - source.y - source.vy
        if (dx == 0.0) dx = jiggle(order)
        if (dy == 0.0) dy = jiggle(order + 1)
        val length = sqrt(dx * dx + dy * dy)
        if (length == 0.0) return@forEachIndexed
        val correction = (length - link.distance) / length * alpha * link.strength
        dx *= correction
        dy *= correction
        target.vx -= dx * link.bias
        target.vy -= dy * link.bias
        source.vx += dx * (1.0 - link.bias)
        source.vy += dy * (1.0 - link.bias)
    }
}

/** forceManyBody: each pair pushes with `charge * alpha / distance`. */
private fun applyCharge(
    nodes: List<ForceNode>,
    charge: Double,
    alpha: Double,
    distanceMaxSquared: Double,
) {
    val count = nodes.size
    for (i in 0 until count) {
        val a = nodes[i]
        for (j in i + 1 until count) {
            val b = nodes[j]
            var dx = b.x - a.x
            var dy = b.y - a.y
            var squared = dx * dx + dy * dy
            if (squared > distanceMaxSquared) continue
            if (dx == 0.0) {
                dx = jiggle(i * count + j)
                squared += dx * dx
            }
            if (dy == 0.0) {
                dy = jiggle(j * count + i)
                squared += dy * dy
            }
            if (squared < FORCE_DISTANCE_MIN_SQUARED) {
                squared = sqrt(FORCE_DISTANCE_MIN_SQUARED * squared)
            }
            val factor = alpha * charge / squared
            a.vx += dx * factor
            a.vy += dy * factor
            b.vx -= dx * factor
            b.vy -= dy * factor
        }
    }
}

/** forceX/forceY: a restoring pull toward the origin. */
private fun applyGravity(nodes: List<ForceNode>, gravity: Double, alpha: Double) {
    for (node in nodes) {
        node.vx += (0.0 - node.x) * gravity * alpha
        node.vy += (0.0 - node.y) * gravity * alpha
    }
}

/** d3's integration step: damp the velocity, then move by it. */
private fun integrate(nodes: List<ForceNode>, velocityDecay: Double) {
    for (node in nodes) {
        node.vx *= velocityDecay
        node.vy *= velocityDecay
        node.x += node.vx
        node.y += node.vy
    }
}

/**
 * A deterministic stand-in for d3's `jiggle()` (which uses `Math.random`):
 * a tiny, never-zero offset indexed by the sorted call order.
 */
private fun jiggle(step: Int): Double {
    val fraction = (step * 0.6180339887498949) % 1.0
    return (0.25 + 0.5 * fraction) * 1e-6
}

// ─── seams and placement ──────────────────────────────────────────────────

/**
 * The desktop's `seededRandom` (question-core.ts) ported bit for bit:
 * FNV-1a 32-bit over the id's UTF-16 code units, then mulberry32.
 */
internal class SeededRandom(seed: String) {
    private var state: Int

    init {
        var hash = 2166136261L.toInt()
        for (character in seed) {
            hash = hash xor character.code
            hash *= 16777619
        }
        state = hash
    }

    /** The next value in `[0, 1)`, exactly mulberry32's step. */
    fun nextDouble(): Double {
        state += 0x6d2b79f5
        var t = (state xor (state ushr 15)) * (1 or state)
        t = (t + (t xor (t ushr 7)) * (61 or t)) xor t
        return ((t xor (t ushr 14)).toLong() and 0xffffffffL) / 4294967296.0
    }
}

/** The desktop bootstrap seed: `(rand - 0.5) * 100` on both axes. */
private fun seededScatter(id: String): Pair<Double, Double> {
    val random = SeededRandom(id)
    var x = (random.nextDouble() - 0.5) * 100.0
    val y = (random.nextDouble() - 0.5) * 100.0
    // The desktop nudges an exact origin seed off zero on x.
    if (x == 0.0 && y == 0.0) x = 0.5
    return x to y
}

/**
 * The deterministic rim for isolated nodes: evenly spaced by id on a circle
 * centered on the settled core's centroid, at the desktop's rim radius.
 */
private fun placeIsolated(
    ids: List<String>,
    connected: List<ForceNode>,
): Map<String, Pair<Double, Double>> {
    if (ids.isEmpty()) return emptyMap()
    val centerX: Double
    val centerY: Double
    val radius: Double
    if (connected.isEmpty()) {
        centerX = 0.0
        centerY = 0.0
        // Nothing to hug: keep neighboring nodes about half a link apart.
        radius = max(1.0, ids.size * RING_SPACING / (2.0 * PI))
    } else {
        centerX = connected.sumOf { it.x } / connected.size
        centerY = connected.sumOf { it.y } / connected.size
        val meanRadius = connected.sumOf { hypot(it.x - centerX, it.y - centerY) } / connected.size
        radius = meanRadius * RING_RIM_SCALE + RING_RIM_PADDING
    }
    return ids.withIndex().associate { (index, id) ->
        val angle = 2.0 * PI * index / ids.size
        id to (centerX + cos(angle) * radius to centerY + sin(angle) * radius)
    }
}

/**
 * Uniformly scales and centers world positions into `0..1` (margin on every
 * side), preserving aspect ratio and relative distances.
 */
private fun normalize(positions: Map<String, Pair<Double, Double>>): Map<String, Pair<Float, Float>> {
    if (positions.isEmpty()) return emptyMap()
    var minX = Double.POSITIVE_INFINITY
    var maxX = Double.NEGATIVE_INFINITY
    var minY = Double.POSITIVE_INFINITY
    var maxY = Double.NEGATIVE_INFINITY
    for ((x, y) in positions.values) {
        minX = min(minX, x)
        maxX = max(maxX, x)
        minY = min(minY, y)
        maxY = max(maxY, y)
    }
    val width = maxX - minX
    val height = maxY - minY
    val span = max(width, height).takeIf { it > 0.0 } ?: 1.0
    val scale = (1.0 - 2.0 * NORMALIZED_MARGIN) / span
    val centerX = (minX + maxX) / 2.0
    val centerY = (minY + maxY) / 2.0
    return positions.mapValues { (_, point) ->
        val x = 0.5 + (point.first - centerX) * scale
        val y = 0.5 + (point.second - centerY) * scale
        x.toFloat().coerceIn(0f, 1f) to y.toFloat().coerceIn(0f, 1f)
    }
}
