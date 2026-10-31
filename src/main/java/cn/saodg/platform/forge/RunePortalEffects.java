package cn.saodg.platform.forge;

import cn.saodg.application.InstanceService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;

import java.util.List;

/** A one-shot scene sent only to this run. The lightning never exists on the server. */
public final class RunePortalEffects {
    public static void opened(InstanceService.RuntimeRun run, ServerLevel level, List<BlockPos> cells) {
        if (cells.isEmpty() || !level.getServer().isSameThread()) { return; }
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (var cell : cells) {
            minX = Math.min(minX, cell.getX()); maxX = Math.max(maxX, cell.getX()); minY = Math.min(minY, cell.getY());
            minZ = Math.min(minZ, cell.getZ()); maxZ = Math.max(maxZ, cell.getZ());
        }
        double x = (minX + maxX + 1) / 2.0, y = minY + .1, z = (minZ + maxZ + 1) / 2.0;
        var origin = BlockPos.containing(x, y, z);
        var recipients = DungeonSounds.nearby(run, level, origin, 48);
        if (recipients.isEmpty()) { return; }

        var bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt != null) {
            bolt.setVisualOnly(true);
            bolt.moveTo(x, y, z);
            // Vanilla clients animate and expire the bolt; no server tick, fire, damage or entity hooks.
            var packet = new ClientboundAddEntityPacket(bolt);
            recipients.forEach(player -> player.connection.send(packet));
        }
        for (int i = 0; i < cells.size(); i += 4) {
            var at = cells.get(i);
            var sparks = new ClientboundLevelParticlesPacket(ParticleTypes.ELECTRIC_SPARK, false,
                    at.getX() + .5, at.getY() + .5, at.getZ() + .5, .35F, .35F, .35F, .12F, 3);
            recipients.forEach(player -> player.connection.send(sparks));
        }
        // A low, expanding ring of air makes the wind visible without hiding the aperture.
        for (int i = 0; i < 24; i++) {
            double angle = i * Math.PI / 12;
            double dx = Math.cos(angle), dz = Math.sin(angle);
            var wind = new ClientboundLevelParticlesPacket(ParticleTypes.CLOUD, false,
                    x + dx * 1.8, y + .3, z + dz * 1.8, (float) dx, .08F, (float) dz, .18F, 0);
            recipients.forEach(player -> player.connection.send(wind));
        }
        DungeonSounds.at(run, level, origin, DungeonSounds.Cue.RUNE_PORTAL_OPEN);
    }

    private RunePortalEffects() {}
}
