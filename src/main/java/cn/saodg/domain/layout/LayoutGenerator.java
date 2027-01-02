package cn.saodg.domain.layout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

public final class LayoutGenerator {
    public static final Cell ENTRANCE_ORIGIN = new Cell(2, 5);
    public record Template(String id, Layout.Kind kind, RoomShape shape, List<Port> ports, List<Integer> rotations, int priority, String portalPort) {
        public Template(String id, Layout.Kind kind, RoomShape shape, List<Port> ports, List<Integer> rotations, int priority) {
            this(id, kind, shape, ports, rotations, priority, "");
        }
        public Template(String id, Layout.Kind kind, RoomShape shape, List<Port> ports, List<Integer> rotations) {
            this(id, kind, shape, ports, rotations, 0);
        }
        public Template {
            ports = List.copyOf(ports);
            rotations = List.copyOf(rotations);
            if (portalPort == null || !portalPort.isEmpty() && ports.stream().noneMatch(port -> port.id().equals(portalPort))) { throw new IllegalArgumentException("missing reserved portal endpoint"); }
            if (ports.isEmpty() || rotations.isEmpty()) { throw new IllegalArgumentException("no ports/rotations"); }
            if (priority < 0 || priority > 100) { throw new IllegalArgumentException("invalid room selection priority"); }
        }
    }

    public Layout generate(long seed, String hash, List<Layout.Kind> sequence, List<Template> pool) {
        return generate(seed, hash, sequence, pool, true);
    }

    private Layout generate(long seed, String hash, List<Layout.Kind> sequence, List<Template> pool, boolean prefer) {
        if (sequence.isEmpty() || sequence.get(0) != Layout.Kind.ENTRANCE
                || sequence.get(sequence.size() - 1) != Layout.Kind.BOSS) {
            throw new IllegalArgumentException("entrance and boss endpoints required");
        }
        // Input order is canonicalized so resource discovery order never affects a seed.
        List<Template> canonical = new ArrayList<>(pool);
        canonical.sort(Comparator.comparing(Template::id));
        int templateCount = canonical.size();
        var compiled = new CompiledTemplate[templateCount];
        var byKind = new EnumMap<Layout.Kind, List<CompiledTemplate>>(Layout.Kind.class);
        var maximumByKind = new EnumMap<Layout.Kind, Integer>(Layout.Kind.class);
        var kindAllSingle = new EnumMap<Layout.Kind, Boolean>(Layout.Kind.class);
        Set<Layout.Kind> largeKinds = new HashSet<>();
        boolean hasPreferred = false;
        boolean hasMainMergeable = false;
        for (int i = 0; i < templateCount; i++) {
            var template = canonical.get(i);
            if (template.priority() > 0) { hasPreferred = true; }
            maximumByKind.merge(template.kind(), template.priority(), Math::max);
            int cellSize = template.shape().cells().size();
            boolean single = cellSize == 1;
            kindAllSingle.merge(template.kind(), single, Boolean::logicalAnd);
            if (cellSize > 1 && template.kind() != Layout.Kind.BOSS && template.kind() != Layout.Kind.ENTRANCE) {
                largeKinds.add(template.kind());
            }
            if (!hasMainMergeable && cellSize > 1 && cellSize <= 4
                    && (template.kind() == Layout.Kind.COMBAT || template.kind() == Layout.Kind.ELITE || template.kind() == Layout.Kind.SAFE)) {
                hasMainMergeable = true;
            }
            var ct = compileTemplate(i, template);
            compiled[i] = ct;
            byKind.computeIfAbsent(template.kind(), ignored -> new ArrayList<>()).add(ct);
        }
        int maximumPriority = 0;
        int largeSeqCount = 0;
        for (int i = 0, n = sequence.size(); i < n; i++) {
            var k = sequence.get(i);
            maximumPriority += maximumByKind.getOrDefault(k, 0);
            if (largeKinds.contains(k)) { largeSeqCount++; }
        }
        Layout best = null; int bestPriority = -1;
        var exhausted = new TreeMap<String, Integer>();
        int largeTarget = Math.min(Math.min(4, Math.max(2, sequence.size() / 4)), largeSeqCount);
        // Keep a merged room on the spine and satisfy the remaining large-room
        // quota on branches, without depending on retired multi-exit prototypes.
        int mainLargeTarget = 1;
        var mainOptions = mainOptions(compiled);
        int maxRooms = sequence.size();
        int[] branchDepth = new int[maxRooms];
        int[] linkDegree = new int[maxRooms];
        long[] usedPortMask = new long[maxRooms];
        long[] roomMask = new long[maxRooms];
        int[] parentRoom = new int[maxRooms];
        int[] parentPortIdx = new int[maxRooms];
        int[] roomTemplateIdx = new int[maxRooms];
        Orientation[] roomOrientation = new Orientation[maxRooms];
        int[] selectedCount = new int[templateCount];
        List<Candidate> candidates = new ArrayList<>(64);
        List<CompiledTemplate> available = new ArrayList<>(templateCount);

        for (int attempt = 0; attempt < 32; attempt++) {
            Random random = new Random(seed ^ (0x9E3779B97F4A7C15L * attempt));
            var plan = MainRoutePlan.create(sequence, random, (kinds, path) -> compatibleMain(kinds, path, mainOptions));
            if (plan == null) { continue; }
            int planSize = plan.order().size();
            int mainSize = plan.cells().size();
            long[] futureAnchorMasks = new long[mainSize];
            long accumFuture = 0L;
            for (int i = mainSize - 1; i >= 0; i--) {
                futureAnchorMasks[i] = accumFuture;
                var c = plan.cells().get(i);
                accumFuture |= 1L << (c.x() * 6 + c.z());
            }
            List<Layout.PlacedRoom> rooms = new ArrayList<>(planSize);
            List<Layout.Link> links = new ArrayList<>(planSize);
            Arrays.fill(branchDepth, 0);
            Arrays.fill(linkDegree, 0);
            Arrays.fill(usedPortMask, 0L);
            Arrays.fill(roomMask, 0L);
            Arrays.fill(parentRoom, -1);
            Arrays.fill(parentPortIdx, -1);
            Arrays.fill(selectedCount, 0);
            long occupiedMask = 0L;
            int mainLargeCount = 0;
            int nonBossLargeCount = 0;
            int totalLargeCount = 0;
            int outpostIndex = -1;
            TrieNode rootTrie = new TrieNode(null);
            TrieNode currentTrie = rootTrie;
            boolean failed = false;
            int choices = 0;

            while (true) {
                if (++choices > 2048) { exhausted.merge("search budget", 1, Integer::sum); failed = true; break; }
                int depth = rooms.size();
                if (depth == planSize) {
                    if (nonBossLargeCount >= largeTarget) { break; }
                    if (depth <= 1) { failed = true; break; }
                    int removed = depth - 1;
                    var popped = rooms.remove(removed);
                    int pRoom = parentRoom[removed];
                    if (pRoom >= 0) {
                        links.remove(links.size() - 1);
                        linkDegree[pRoom]--;
                        linkDegree[removed]--;
                        usedPortMask[pRoom] &= ~(1L << parentPortIdx[removed]);
                        parentRoom[removed] = -1;
                        parentPortIdx[removed] = -1;
                    }
                    usedPortMask[removed] = 0L;
                    branchDepth[removed] = 0;
                    occupiedMask &= ~roomMask[removed];
                    roomMask[removed] = 0L;
                    selectedCount[roomTemplateIdx[removed]]--;
                    if (popped.shape().cells().size() > 1) {
                        totalLargeCount--;
                        if (popped.kind() != Layout.Kind.BOSS) { nonBossLargeCount--; }
                        if (removed < mainSize) { mainLargeCount--; }
                    }
                    if (popped.kind() == Layout.Kind.OUTPOST) { outpostIndex = -1; }
                    currentTrie = currentTrie.parent;
                    continue;
                }
                Layout.Kind kind = plan.order().get(depth);
                boolean mainRoom = depth < mainSize;
                Set<ChoiceGeometry> previousChoices = currentTrie.tried;
                boolean hasPrevChoices = previousChoices != null && !previousChoices.isEmpty();

                candidates.clear();
                available.clear();
                var kindTemplates = byKind.get(kind);
                if (kindTemplates != null) {
                    if (depth == 0) {
                        if (!kindTemplates.isEmpty()) { available.add(kindTemplates.get(0)); }
                    } else {
                        available.addAll(kindTemplates);
                        Collections.shuffle(available, random);
                    }
                }

                Cell currentAnchor = mainRoom ? plan.cells().get(depth) : null;
                long currentAnchorBit = mainRoom ? (1L << (currentAnchor.x() * 6 + currentAnchor.z())) : 0L;
                long futureAnchors = mainRoom ? futureAnchorMasks[depth] : 0L;
                boolean checkNextMainPort = mainRoom && depth + 1 < mainSize;
                Cell nextAnchor = checkNextMainPort ? plan.cells().get(depth + 1) : null;
                int nextStepDx = checkNextMainPort ? nextAnchor.x() - currentAnchor.x() : 0;
                int nextStepDz = checkNextMainPort ? nextAnchor.z() - currentAnchor.z() : 0;
                boolean nextIsSingle = checkNextMainPort && kindAllSingle.getOrDefault(plan.order().get(depth + 1), true);
                int prevMainStepDx = (mainRoom && depth > 0) ? currentAnchor.x() - plan.cells().get(depth - 1).x() : 0;
                int prevMainStepDz = (mainRoom && depth > 0) ? currentAnchor.z() - plan.cells().get(depth - 1).z() : 0;

                for (int ti = 0, tn = available.size(); ti < tn; ti++) {
                    CompiledTemplate ct = available.get(ti);
                    Template template = ct.template;
                    int cellCount = ct.cellCount;
                    if (kind == Layout.Kind.BOSS ? !ct.supportedArena
                            : mainRoom && (depth == 0 || mainLargeCount >= mainLargeTarget) && cellCount != 1) { continue; }
                    if (mainRoom && cellCount > 4) { continue; }
                    Orientation[] orients = ct.orientations;
                    for (int ri = 0, rn = orients.length; ri < rn; ri++) {
                        Orientation orientation = orients[ri];
                        int rotation = orientation.rotation;
                        if (depth == 0 && rotation != ct.minRotation) { continue; }
                        if (kind == Layout.Kind.BOSS) {
                            long bossMask = fitsBoss(Layout.BOSS_ARENA_ORIGIN.x(), Layout.BOSS_ARENA_ORIGIN.z(), orientation, occupiedMask);
                            if (bossMask < 0L) { continue; }
                            var blood = rooms.get(outpostIndex);
                            Orientation bloodOrient = roomOrientation[outpostIndex];
                            long bloodUsed = usedPortMask[outpostIndex];
                            int bloodReservedIdx = compiled[roomTemplateIdx[outpostIndex]].portalPortIndex;
                            for (int epi = 0; epi < bloodOrient.portCount; epi++) {
                                if ((bloodUsed & (1L << epi)) != 0L) { continue; }
                                if (bloodReservedIdx >= 0 && epi != bloodReservedIdx) { continue; }
                                if (hasPrevChoices && previousChoices.contains(new ChoiceGeometry(
                                        kind, orientation.shape, orientation.geometry, Layout.BOSS_ARENA_ORIGIN,
                                        outpostIndex, bloodOrient.portIds[epi], orientation.portGeometries[0]))) { continue; }
                                var link = new Layout.Link(outpostIndex, bloodOrient.portIds[epi], depth, orientation.portIds[0], true, true);
                                candidates.add(new Candidate(ct, orientation, Layout.BOSS_ARENA_ORIGIN, bossMask, link, outpostIndex, epi, 0));
                            }
                        } else if (depth == 0) {
                            long mask = fitsGrid(ENTRANCE_ORIGIN.x(), ENTRANCE_ORIGIN.z(), orientation, occupiedMask);
                            if (mask < 0L) { continue; }
                            if (mainRoom) {
                                if ((mask & currentAnchorBit) == 0L || (mask & futureAnchors) != 0L) { continue; }
                                if (checkNextMainPort && !hasValidNextMainPort(orientation, ENTRANCE_ORIGIN.x(), ENTRANCE_ORIGIN.z(),
                                        -1, nextStepDx, nextStepDz, nextAnchor, nextIsSingle || mainLargeCount + (cellCount > 1 ? 1 : 0) >= mainLargeTarget)) { continue; }
                            }
                            if (hasPrevChoices && previousChoices.contains(new ChoiceGeometry(
                                    kind, orientation.shape, orientation.geometry, ENTRANCE_ORIGIN, -1, "", null))) { continue; }
                            candidates.add(new Candidate(ct, orientation, ENTRANCE_ORIGIN, mask, null, -1, -1, -1));
                        } else {
                            int startExisting = mainRoom ? depth - 1 : 0;
                            int endExisting = mainRoom ? depth : depth;
                            for (int ei = startExisting; ei < endExisting; ei++) {
                                var existing = rooms.get(ei);
                                var existingKind = existing.kind();
                                if (existingKind == Layout.Kind.BOSS || existingKind == Layout.Kind.PUZZLE) { continue; }
                                Orientation existingOrient = roomOrientation[ei];
                                if (!mainRoom && (existingKind == Layout.Kind.ENTRANCE || existingKind == Layout.Kind.OUTPOST
                                        || branchDepth[ei] >= 2 || linkDegree[ei] >= existingOrient.portCount)) { continue; }
                                if (kind == Layout.Kind.OUTPOST && existingKind != Layout.Kind.COMBAT && existingKind != Layout.Kind.ELITE) { continue; }
                                int exOriginX = existing.origin().x();
                                int exOriginZ = existing.origin().z();
                                long exUsed = usedPortMask[ei];
                                for (int epi = 0; epi < existingOrient.portCount; epi++) {
                                    Facing exFacing = existingOrient.portFacing[epi];
                                    if (mainRoom && (exFacing.dx != prevMainStepDx || exFacing.dz != prevMainStepDz)) { continue; }
                                    if ((exUsed & (1L << epi)) != 0L) { continue; }
                                    Facing neededFacing = exFacing.opposite();
                                    int exMinX = exOriginX * 48 + existingOrient.portMinX[epi] + exFacing.dx;
                                    int exMinY = existingOrient.portMinY[epi];
                                    int exMinZ = exOriginZ * 48 + existingOrient.portMinZ[epi] + exFacing.dz;
                                    int exSpanX = existingOrient.portMaxX[epi] - existingOrient.portMinX[epi];
                                    int exMaxY = existingOrient.portMaxY[epi];
                                    int exSpanZ = existingOrient.portMaxZ[epi] - existingOrient.portMinZ[epi];
                                    for (int pi = 0; pi < orientation.portCount; pi++) {
                                        if (orientation.portIsPortal[pi]) { continue; }
                                        if (orientation.portFacing[pi] != neededFacing) { continue; }
                                        if (orientation.portMinY[pi] != exMinY || orientation.portMaxY[pi] != exMaxY) { continue; }
                                        if ((orientation.portMaxX[pi] - orientation.portMinX[pi]) != exSpanX
                                                || (orientation.portMaxZ[pi] - orientation.portMinZ[pi]) != exSpanZ) { continue; }
                                        int dx = exMinX - orientation.portMinX[pi];
                                        int dz = exMinZ - orientation.portMinZ[pi];
                                        if (Math.floorMod(dx, 48) != 0 || Math.floorMod(dz, 48) != 0) { continue; }
                                        int ox = dx / 48, oz = dz / 48;
                                        long mask = fitsGrid(ox, oz, orientation, occupiedMask);
                                        if (mask < 0L) { continue; }
                                        if (mainRoom) {
                                            if ((mask & currentAnchorBit) == 0L || (mask & futureAnchors) != 0L) { continue; }
                                            if (checkNextMainPort && !hasValidNextMainPort(orientation, ox, oz,
                                                    pi, nextStepDx, nextStepDz, nextAnchor, nextIsSingle || mainLargeCount + (cellCount > 1 ? 1 : 0) >= mainLargeTarget)) { continue; }
                                        }
                                        Cell origin = new Cell(ox, oz);
                                        if (hasPrevChoices && previousChoices.contains(new ChoiceGeometry(
                                                kind, orientation.shape, orientation.geometry, origin,
                                                ei, existingOrient.portIds[epi], orientation.portGeometries[pi]))) { continue; }
                                        var link = new Layout.Link(ei, existingOrient.portIds[epi], depth, orientation.portIds[pi], false);
                                        candidates.add(new Candidate(ct, orientation, origin, mask, link, ei, epi, pi));
                                    }
                                }
                            }
                        }
                    }
                }

                if (mainRoom && !candidates.isEmpty()) {
                    if (mainLargeCount < mainLargeTarget && depth > 0) {
                        boolean anyLarge = false;
                        for (int i = 0, n = candidates.size(); i < n; i++) {
                            if (candidates.get(i).ct.cellCount > 1) { anyLarge = true; break; }
                        }
                        if (anyLarge) {
                            candidates.removeIf(c -> c.ct.cellCount == 1);
                        }
                    }
                    // The first branch must attach near the entrance. Two-port refined halls can
                    // consume both main-route ports, so reserve an actual spare junction first.
                    if (hasPreferred && depth == 2 && planSize > mainSize + 1 && roomOrientation[1].portCount < 3) {
                        boolean anyThree = false;
                        for (int i = 0, n = candidates.size(); i < n; i++) {
                            if (candidates.get(i).orientation.portCount >= 3) { anyThree = true; break; }
                        }
                        if (anyThree) {
                            candidates.removeIf(c -> c.orientation.portCount < 3);
                        }
                    }
                } else if (!mainRoom && kind != Layout.Kind.BOSS && !candidates.isEmpty()) {
                    if (depth == mainSize) {
                        // Prefer the earliest physically connectable spine room. A curated
                        // two-door room cannot provide a third exit just because its index is 1/2.
                        int earliest = Integer.MAX_VALUE;
                        for (int i = 0, n = candidates.size(); i < n; i++) {
                            int a = candidates.get(i).parentRoom;
                            if (a < earliest) { earliest = a; }
                        }
                        final int minParent = earliest;
                        candidates.removeIf(c -> c.parentRoom != minParent);
                    }
                    if (totalLargeCount < largeTarget) {
                        boolean anyLarge = false;
                        for (int i = 0, n = candidates.size(); i < n; i++) {
                            if (candidates.get(i).ct.cellCount > 1) { anyLarge = true; break; }
                        }
                        if (anyLarge) {
                            candidates.removeIf(c -> c.ct.cellCount == 1);
                        }
                    }
                    int minDepth = Integer.MAX_VALUE;
                    for (int i = 0, n = candidates.size(); i < n; i++) {
                        int d = branchDepth[candidates.get(i).parentRoom];
                        if (d < minDepth) { minDepth = d; }
                    }
                    final int targetDepth = minDepth;
                    candidates.removeIf(c -> branchDepth[c.parentRoom] != targetDepth);

                    int minLoad = Integer.MAX_VALUE;
                    for (int i = 0, n = candidates.size(); i < n; i++) {
                        int l = linkDegree[candidates.get(i).parentRoom];
                        if (l < minLoad) { minLoad = l; }
                    }
                    final int targetLoad = minLoad;
                    candidates.removeIf(c -> linkDegree[c.parentRoom] != targetLoad);
                }

                if (prefer && !candidates.isEmpty()) {
                    int maxPrio = 0;
                    for (int i = 0, n = candidates.size(); i < n; i++) {
                        int p = candidates.get(i).ct.template.priority();
                        if (p > maxPrio) { maxPrio = p; }
                    }
                    if (maxPrio > 0) {
                        final int targetPrio = maxPrio;
                        candidates.removeIf(c -> c.ct.template.priority() < targetPrio);
                    }
                }
                if (!candidates.isEmpty()) {
                    boolean hasUnused = false;
                    for (int i = 0, n = candidates.size(); i < n; i++) {
                        if (selectedCount[candidates.get(i).ct.index] == 0) { hasUnused = true; break; }
                    }
                    if (hasUnused) {
                        candidates.removeIf(c -> selectedCount[c.ct.index] > 0);
                    }
                }

                boolean backtrack = false;
                if (candidates.isEmpty()) {
                    exhausted.merge(kind + (mainRoom ? " spine" : " branch"), 1, Integer::sum);
                    backtrack = true;
                } else if (kind == Layout.Kind.OUTPOST && mainLargeCount == 0 && hasMainMergeable) {
                    backtrack = true;
                }
                if (backtrack) {
                    if (depth <= 1) { failed = true; break; }
                    int removed = depth - 1;
                    var popped = rooms.remove(removed);
                    int pRoom = parentRoom[removed];
                    if (pRoom >= 0) {
                        links.remove(links.size() - 1);
                        linkDegree[pRoom]--;
                        linkDegree[removed]--;
                        usedPortMask[pRoom] &= ~(1L << parentPortIdx[removed]);
                        parentRoom[removed] = -1;
                        parentPortIdx[removed] = -1;
                    }
                    usedPortMask[removed] = 0L;
                    branchDepth[removed] = 0;
                    occupiedMask &= ~roomMask[removed];
                    roomMask[removed] = 0L;
                    selectedCount[roomTemplateIdx[removed]]--;
                    if (popped.shape().cells().size() > 1) {
                        totalLargeCount--;
                        if (popped.kind() != Layout.Kind.BOSS) { nonBossLargeCount--; }
                        if (removed < mainSize) { mainLargeCount--; }
                    }
                    if (popped.kind() == Layout.Kind.OUTPOST) { outpostIndex = -1; }
                    currentTrie = currentTrie.parent;
                    continue;
                }

                Candidate c = candidates.get(random.nextInt(candidates.size()));
                currentTrie.markTried(geometry(c));
                var room = new Layout.PlacedRoom(depth, c.ct.template.id(), kind, c.origin,
                        c.orientation.rotation, c.orientation.shape, c.orientation.ports);
                rooms.add(room);
                roomTemplateIdx[depth] = c.ct.index;
                roomOrientation[depth] = c.orientation;
                roomMask[depth] = c.occupiedMask;
                occupiedMask |= c.occupiedMask;
                selectedCount[c.ct.index]++;
                branchDepth[depth] = mainRoom || kind == Layout.Kind.BOSS ? 0 : branchDepth[c.parentRoom] + 1;
                if (c.ct.cellCount > 1) {
                    totalLargeCount++;
                    if (kind != Layout.Kind.BOSS) { nonBossLargeCount++; }
                    if (mainRoom) { mainLargeCount++; }
                }
                if (kind == Layout.Kind.OUTPOST) { outpostIndex = depth; }
                if (c.link != null) {
                    links.add(c.link);
                    parentRoom[depth] = c.parentRoom;
                    parentPortIdx[depth] = c.parentPortIdx;
                    linkDegree[c.parentRoom]++;
                    linkDegree[depth]++;
                    usedPortMask[c.parentRoom] |= (1L << c.parentPortIdx);
                    usedPortMask[depth] |= (1L << c.childPortIdx);
                } else {
                    parentRoom[depth] = -1;
                    parentPortIdx[depth] = -1;
                }
                long roomKey = encodeRoomKey(c.ct.index, c.orientation.rotation, c.origin.x(), c.origin.z());
                currentTrie = currentTrie.child(roomKey);
            }

            if (!failed && nonBossLargeCount >= largeTarget) {
                Layout layout = new Layout(seed, hash, rooms, links);
                layout.validate(6);
                if (!hasPreferred) { return layout; }
                int score = 0;
                for (int i = 0; i < planSize; i++) {
                    score += compiled[roomTemplateIdx[i]].template.priority();
                }
                if (score == maximumPriority) { return layout; }
                if (score > bestPriority) { best = layout; bestPriority = score; }
            }
        }
        if (best != null) { return best; }
        if (hasPreferred) {
            if (prefer) { return generate(seed, hash, sequence, pool, false); }
            var fallback = new ArrayList<Template>();
            for (var template : pool) { if (template.priority() == 0) { fallback.add(template); } }
            boolean allKindsCovered = true;
            for (var kind : sequence) {
                boolean found = false;
                for (var template : fallback) { if (template.kind() == kind) { found = true; break; } }
                if (!found) { allKindsCovered = false; break; }
            }
            if (allKindsCovered) {
                return generate(seed, hash, sequence, fallback, false);
            }
        }
        throw new IllegalStateException("layout exhausted bounded attempts; seed=" + seed + ", content=" + hash + ", failures=" + exhausted);
    }

    private static long encodeRoomKey(int templateIdx, int rotation, int ox, int oz) {
        return ((long) templateIdx << 24) | ((rotation & 3L) << 20) | (((ox + 64L) & 0x3FFL) << 10) | ((oz + 64L) & 0x3FFL);
    }

    private static long fitsGrid(int ox, int oz, Orientation orientation, long occupiedMask) {
        long mask = 0L;
        int[] dxs = orientation.cellDx;
        int[] dzs = orientation.cellDz;
        for (int i = 0, n = dxs.length; i < n; i++) {
            int x = ox + dxs[i];
            int z = oz + dzs[i];
            if ((x | z) < 0 || x >= 6 || z >= 6) { return -1L; }
            long bit = 1L << (x * 6 + z);
            if ((occupiedMask & bit) != 0L) { return -1L; }
            mask |= bit;
        }
        return mask;
    }

    private static long fitsBoss(int ox, int oz, Orientation orientation, long occupiedMask) {
        if (ox != Layout.BOSS_ARENA_ORIGIN.x() || oz != Layout.BOSS_ARENA_ORIGIN.z() || !Layout.supportedArenaShape(orientation.shape)) {
            return -1L;
        }
        long mask = 0L;
        int[] dxs = orientation.cellDx;
        int[] dzs = orientation.cellDz;
        for (int i = 0, n = dxs.length; i < n; i++) {
            int x = ox + dxs[i];
            int z = oz + dzs[i];
            if (x < Layout.BOSS_ARENA_ORIGIN.x() || x >= Layout.BOSS_ARENA_ORIGIN.x() + 2
                    || z < Layout.BOSS_ARENA_ORIGIN.z() || z >= Layout.BOSS_ARENA_ORIGIN.z() + 2) { return -1L; }
            long bit = 1L << (36 + (x - Layout.BOSS_ARENA_ORIGIN.x()) * 2 + (z - Layout.BOSS_ARENA_ORIGIN.z()));
            if ((occupiedMask & bit) != 0L) { return -1L; }
            mask |= bit;
        }
        return mask;
    }

    private static boolean hasValidNextMainPort(Orientation orientation, int ox, int oz, int incomingPortIdx,
                                                int nextStepDx, int nextStepDz, Cell nextAnchor, boolean requireExactCell) {
        int nx = nextAnchor.x(), nz = nextAnchor.z();
        for (int i = 0, n = orientation.portCount; i < n; i++) {
            if (i == incomingPortIdx || orientation.portIsPortal[i]) { continue; }
            Facing facing = orientation.portFacing[i];
            if (facing.dx != nextStepDx || facing.dz != nextStepDz) { continue; }
            if (!requireExactCell
                    || (ox + orientation.portCellX[i] + facing.dx == nx && oz + orientation.portCellZ[i] + facing.dz == nz)) {
                return true;
            }
        }
        return false;
    }

    private static final class TrieNode {
        final TrieNode parent;
        Set<ChoiceGeometry> tried;
        Map<Long, TrieNode> children;

        TrieNode(TrieNode parent) { this.parent = parent; }

        void markTried(ChoiceGeometry geometry) {
            if (tried == null) { tried = new HashSet<>(8); }
            tried.add(geometry);
        }

        TrieNode child(long roomKey) {
            if (children == null) { children = new HashMap<>(4); }
            TrieNode next = children.get(roomKey);
            if (next == null) {
                next = new TrieNode(this);
                children.put(roomKey, next);
            }
            return next;
        }
    }

    private static final class CompiledTemplate {
        final int index;
        final Template template;
        final int cellCount;
        final boolean supportedArena;
        final int minRotation;
        final int portalPortIndex;
        final Orientation[] orientations;

        CompiledTemplate(int index, Template template, int minRotation, int portalPortIndex, Orientation[] orientations) {
            this.index = index;
            this.template = template;
            this.cellCount = template.shape().cells().size();
            this.supportedArena = Layout.supportedArenaShape(template.shape());
            this.minRotation = minRotation;
            this.portalPortIndex = portalPortIndex;
            this.orientations = orientations;
        }
    }

    private static final class Orientation {
        final int rotation;
        final RoomShape shape;
        final List<Port> ports;
        final int portCount;
        final String[] portIds;
        final int[] portMinX, portMinY, portMinZ, portMaxX, portMaxY, portMaxZ;
        final int[] portCellX, portCellZ;
        final Facing[] portFacing;
        final boolean[] portIsPortal;
        final int[] cellDx, cellDz;
        final List<PortGeometry> geometry;
        final PortGeometry[] portGeometries;

        Orientation(int rotation, RoomShape shape, List<Port> ports, String portalPort,
                    List<PortGeometry> geometry, PortGeometry[] portGeometries) {
            this.rotation = rotation;
            this.shape = shape;
            this.ports = ports;
            this.portCount = ports.size();
            this.portIds = new String[portCount];
            this.portMinX = new int[portCount];
            this.portMinY = new int[portCount];
            this.portMinZ = new int[portCount];
            this.portMaxX = new int[portCount];
            this.portMaxY = new int[portCount];
            this.portMaxZ = new int[portCount];
            this.portCellX = new int[portCount];
            this.portCellZ = new int[portCount];
            this.portFacing = new Facing[portCount];
            this.portIsPortal = new boolean[portCount];
            for (int i = 0; i < portCount; i++) {
                Port p = ports.get(i);
                this.portIds[i] = p.id();
                this.portMinX[i] = p.min().x();
                this.portMinY[i] = p.min().y();
                this.portMinZ[i] = p.min().z();
                this.portMaxX[i] = p.max().x();
                this.portMaxY[i] = p.max().y();
                this.portMaxZ[i] = p.max().z();
                this.portCellX[i] = p.min().x() / 48;
                this.portCellZ[i] = p.min().z() / 48;
                this.portFacing[i] = p.facing();
                this.portIsPortal[i] = p.id().equals(portalPort);
            }
            var cells = shape.cells();
            this.cellDx = new int[cells.size()];
            this.cellDz = new int[cells.size()];
            int ci = 0;
            for (Cell cell : cells) {
                this.cellDx[ci] = cell.x();
                this.cellDz[ci] = cell.z();
                ci++;
            }
            this.geometry = geometry;
            this.portGeometries = portGeometries;
        }
    }

    private record Candidate(CompiledTemplate ct, Orientation orientation, Cell origin, long occupiedMask,
                             Layout.Link link, int parentRoom, int parentPortIdx, int childPortIdx) {}
    private record PortGeometry(Point min, Point max, Facing facing, boolean portal) {}
    private record MainOptionKey(Layout.Kind kind, RoomShape shape, List<PortGeometry> ports) {}
    private static final class CompiledMainOption {
        final int[] cellDx, cellDz;
        final int[] cellDirMask;
        final boolean merged;

        CompiledMainOption(RoomShape shape, List<PortGeometry> ports) {
            var cells = shape.cells();
            int n = cells.size();
            this.cellDx = new int[n];
            this.cellDz = new int[n];
            this.cellDirMask = new int[n];
            this.merged = n > 1;
            int idx = 0;
            for (Cell cell : cells) {
                this.cellDx[idx] = cell.x();
                this.cellDz[idx] = cell.z();
                idx++;
            }
            for (int pi = 0, pn = ports.size(); pi < pn; pi++) {
                PortGeometry p = ports.get(pi);
                int px = p.min().x() / 48, pz = p.min().z() / 48;
                int bit = 1 << p.facing().ordinal();
                for (int i = 0; i < n; i++) {
                    if (this.cellDx[i] == px && this.cellDz[i] == pz) {
                        this.cellDirMask[i] |= bit;
                    }
                }
            }
        }
    }

    /** Immutable geometry is compiled once per template rotation, never per search candidate. */
    private static CompiledTemplate compileTemplate(int index, Template template) {
        var rotations = template.rotations();
        int minRotation = Integer.MAX_VALUE;
        for (int r : rotations) { if (r < minRotation) { minRotation = r; } }
        int portalPortIndex = -1;
        if (!template.portalPort().isEmpty()) {
            for (int i = 0, n = template.ports().size(); i < n; i++) {
                if (template.ports().get(i).id().equals(template.portalPort())) { portalPortIndex = i; break; }
            }
        }
        Orientation[] orientations = new Orientation[rotations.size()];
        for (int ri = 0, rn = rotations.size(); ri < rn; ri++) {
            int rotation = rotations.get(ri);
            var rotatedPorts = new ArrayList<Port>(template.ports().size());
            var portGeoms = new PortGeometry[template.ports().size()];
            var sortedGeoms = new ArrayList<PortGeometry>(template.ports().size());
            for (int pi = 0, pn = template.ports().size(); pi < pn; pi++) {
                Port rotated = template.ports().get(pi).rotate(template.shape(), rotation, 48);
                rotatedPorts.add(rotated);
                var pg = new PortGeometry(rotated.min(), rotated.max(), rotated.facing(), rotated.id().equals(template.portalPort()));
                portGeoms[pi] = pg;
                sortedGeoms.add(pg);
            }
            sortedGeoms.sort(Comparator.comparing(PortGeometry::toString));
            orientations[ri] = new Orientation(rotation, template.shape().rotate(rotation), List.copyOf(rotatedPorts),
                    template.portalPort(), List.copyOf(sortedGeoms), portGeoms);
        }
        return new CompiledTemplate(index, template, minRotation, portalPortIndex, orientations);
    }

    private static EnumMap<Layout.Kind, CompiledMainOption[]> mainOptions(CompiledTemplate[] templates) {
        var dedup = new EnumMap<Layout.Kind, Set<MainOptionKey>>(Layout.Kind.class);
        String entrance = "";
        for (var ct : templates) {
            if (ct.template.kind() == Layout.Kind.ENTRANCE) { entrance = ct.template.id(); break; }
        }
        for (var ct : templates) {
            var template = ct.template;
            if (ct.cellCount > 4 || template.kind() == Layout.Kind.ENTRANCE && !template.id().equals(entrance)) { continue; }
            for (var orientation : ct.orientations) {
                if (template.kind() == Layout.Kind.ENTRANCE && (ct.cellCount != 1 || orientation.rotation != ct.minRotation)) { continue; }
                var ports = new ArrayList<PortGeometry>(orientation.geometry.size());
                for (var pg : orientation.geometry) { if (!pg.portal()) { ports.add(pg); } }
                dedup.computeIfAbsent(template.kind(), ignored -> new HashSet<>())
                        .add(new MainOptionKey(template.kind(), orientation.shape, List.copyOf(ports)));
            }
        }
        var result = new EnumMap<Layout.Kind, CompiledMainOption[]>(Layout.Kind.class);
        for (var entry : dedup.entrySet()) {
            var arr = new CompiledMainOption[entry.getValue().size()];
            int i = 0;
            for (var key : entry.getValue()) { arr[i++] = new CompiledMainOption(key.shape(), key.ports()); }
            result.put(entry.getKey(), arr);
        }
        return result;
    }

    private static boolean compatibleMain(List<Layout.Kind> kinds, List<Cell> path, EnumMap<Layout.Kind, CompiledMainOption[]> options) {
        int pathLen = path.size();
        long pathMask = 0L;
        for (int i = 0; i < pathLen; i++) {
            Cell c = path.get(i);
            pathMask |= 1L << (c.x() * 6 + c.z());
        }
        boolean merged = false;
        boolean needsMerged = false;
        for (int index = 0; index < pathLen; index++) {
            CompiledMainOption[] opts = options.get(kinds.get(index));
            if (opts == null || opts.length == 0) { return false; }
            Cell anchor = path.get(index);
            int ax = anchor.x(), az = anchor.z();
            long otherPathMask = pathMask & ~(1L << (ax * 6 + az));
            int reqDirMask = 0;
            if (index > 0) {
                Cell before = path.get(index - 1);
                reqDirMask |= dirBit(before.x() - ax, before.z() - az);
            }
            if (index + 1 < pathLen) {
                Cell after = path.get(index + 1);
                reqDirMask |= dirBit(after.x() - ax, after.z() - az);
            }
            boolean found = false;
            for (int oi = 0, on = opts.length; oi < on; oi++) {
                CompiledMainOption opt = opts[oi];
                if (opt.merged) { needsMerged = true; }
                if (found && (merged || !opt.merged)) { continue; }
                int[] dxs = opt.cellDx, dzs = opt.cellDz, dirMasks = opt.cellDirMask;
                int cn = dxs.length;
                for (int li = 0; li < cn; li++) {
                    if ((dirMasks[li] & reqDirMask) != reqDirMask) { continue; }
                    int ox = ax - dxs[li], oz = az - dzs[li];
                    boolean fits = true;
                    for (int ci = 0; ci < cn; ci++) {
                        int x = ox + dxs[ci], z = oz + dzs[ci];
                        if ((x | z) < 0 || x >= 6 || z >= 6 || (otherPathMask & (1L << (x * 6 + z))) != 0L) {
                            fits = false; break;
                        }
                    }
                    if (fits) {
                        found = true;
                        merged |= opt.merged;
                        break;
                    }
                }
            }
            if (!found) { return false; }
        }
        return !needsMerged || merged;
    }

    private static int dirBit(int dx, int dz) {
        if (dz == -1) { return 1 << Facing.NORTH.ordinal(); }
        if (dx == 1) { return 1 << Facing.EAST.ordinal(); }
        if (dz == 1) { return 1 << Facing.SOUTH.ordinal(); }
        return 1 << Facing.WEST.ordinal();
    }

    private record ChoiceGeometry(Layout.Kind kind, RoomShape shape, List<PortGeometry> ports, Cell origin,
                                  int parent, String parentPort, PortGeometry entry) {}
    private static ChoiceGeometry geometry(Candidate candidate) {
        PortGeometry entry = candidate.link == null ? null : candidate.orientation.portGeometries[candidate.childPortIdx];
        return new ChoiceGeometry(candidate.ct.template.kind(), candidate.orientation.shape, candidate.orientation.geometry,
                candidate.origin, candidate.parentRoom, candidate.link == null ? "" : candidate.link.portA(), entry);
    }
}
