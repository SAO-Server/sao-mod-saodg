package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.application.SkillMovementPolicy;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;

/** Execute the actual native follow callback synchronously before periodic position correction can hide a bypass. */
final class NativePetFollowProbe {
    static Map<String, Object> verify(InstanceService runtime, InstanceService.RuntimeRun run, ServerPlayer owner, Mob pet, NativeTrialProbe other) throws Exception {
        var report = new LinkedHashMap<String, Object>(); var ownerHome = owner.position(); var petHome = pet.position();
        var source = runtime.encounters().roomAt(run, pet.blockPosition());
        var constructor = Class.forName("cn.blockforge.generated.mod1cab0b39.SaoPet$PetFollowGoal")
                .getDeclaredConstructor(Class.forName("cn.blockforge.generated.mod1cab0b39.SaoPet")); constructor.setAccessible(true);
        var goal = (Goal) constructor.newInstance(pet); pet.setTarget(null);
        try {
            Vec3 sameRoom = sameRoomPoint(runtime, run, owner, pet, source.index()); owner.setPos(sameRoom);
            require(goal.canUse(), "Actual follow goal did not select its long-distance native teleport branch");
            Vec3 destination = sameRoom.add(.8, 0, .8); goal.tick();
            require(pet.position().distanceToSqr(destination) < 1.0E-8, "Legal same-room native follow teleport was blocked or changed");
            report.put("same_room_native_teleport_and_original_offset_preserved", true);
            report.put("same_room_distance_squared", petHome.distanceToSqr(destination));
            pet.setPos(petHome); owner.setPos(ownerHome); runtime.encounters().authorizedSkillLocation(run, owner);
            var closed = run.layout.links().stream().filter(link -> !link.portal() && (link.a() == source.index() || link.b() == source.index())
                    && runtime.encounters().isLinkLocked(run, link)).findFirst().orElseThrow();
            int to = closed.a() == source.index() ? closed.b() : closed.a();
            var placed = run.layout.rooms().get(to); var definition = run.snapshot.rooms().get(placed.definitionId());
            var block = StructurePlacer.world(run.record.slot, placed, definition, definition.arrival());
            var behind = new Vec3(block.getX() + .5, block.getY(), block.getZ() + .5);
            require(ReturnLocation.safe(owner.serverLevel(), behind.x, behind.y, behind.z) && pet.position().distanceToSqr(behind) > 900, "Closed-door follow control is not a safe distant destination");
            owner.setPos(behind); require(goal.canUse(), "Native closed-door follow callback was not exercised");
            goal.tick(); require(pet.position().distanceToSqr(petHome) < 1.0E-8, "Native follow crossed a closed route door before periodic correction");
            report.put("closed_route_link", run.layout.links().indexOf(closed)); report.put("closed_door_teleport_rejected_before_position_change", true);
            owner.setPos(other.actors.get(0).player().position()); require(goal.canUse(), "Native foreign-slot follow callback was not exercised");
            goal.tick(); require(pet.position().distanceToSqr(petHome) < 1.0E-8, "Native follow entered another instance before periodic correction");
            report.put("foreign_instance_teleport_rejected_before_position_change", true);
            report.put("scope", "actual_native_follow_callback_with_controlled_owner_positions_not_legal_player_door_crossing_or_full_follow_ai");
            return report;
        } finally { pet.setPos(petHome); owner.setPos(ownerHome); runtime.encounters().authorizedSkillLocation(run, owner); }
    }

    private static Vec3 sameRoomPoint(InstanceService runtime, InstanceService.RuntimeRun run, ServerPlayer owner, Mob pet, int room) {
        for (int minimum : new int[] {70, 33}) { for (var region : run.record.regions) {
            if (region.room() != room) { continue; }
            for (int x = 4; x <= 42; x += 3) { for (int z = 4; z <= 42; z += 3) {
                var point = new Vec3(run.record.slot * 1024 + region.cell().x() * region.stride() + x + .5, pet.getY(), region.cell().z() * region.stride() + z + .5);
                if (pet.position().distanceToSqr(point) <= minimum * minimum || !ReturnLocation.safe(owner.serverLevel(), point.x, point.y, point.z)) { continue; }
                if (SkillMovementPolicy.allowsCompanionTeleport(pet, point.add(.8, 0, .8))) { return point; }
            } }
        } }
        throw new IllegalStateException("No legal same-room long-distance native follow control");
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
