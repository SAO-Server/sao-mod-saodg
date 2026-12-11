package cn.saodg.integration.sao;

import cn.saodg.api.CompanionPort.Binding;
import cn.saodg.api.CompanionPort.Recall;
import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saomod.core.api.PetRecoveryApi;
import cn.saomod.core.api.SaoCoreApi;
import cn.saomod.core.api.SaoCoreEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModList;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Optional Core integration. Only the loaded runtime helper links against Core classes. */
public final class SaoCoreApiBridge {
    public static boolean isLoaded() {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded("sao_core");
    }

    public static void init() {
        if (isLoaded()) {
            CoreRuntime.register();
        }
    }

    public static int profileLevel(Player player) {
        return isLoaded() ? CoreRuntime.level(player) : 0;
    }

    public static int profileProfession(Player player) {
        return isLoaded() ? CoreRuntime.profession(player) : 0;
    }

    public static String profileProfessionName(int profession) {
        return isLoaded() ? CoreRuntime.professionName(profession) : "";
    }

    public static boolean isDowned(Player player) {
        return isLoaded() && CoreRuntime.isDowned(player);
    }

    public static int downedTicks(Player player) {
        return isLoaded() ? CoreRuntime.downedTicks(player) : 0;
    }

    public static int rescueTicks(Player player) {
        return isLoaded() ? CoreRuntime.rescueTicks(player) : 0;
    }

    public static Optional<String> partyId(Player player) {
        return isLoaded() ? CoreRuntime.partyId(player) : Optional.empty();
    }

    public static List<UUID> partyMembers(ServerPlayer player) {
        return isLoaded() ? CoreRuntime.partyMembers(player) : List.of();
    }

    public static int unlockedFloor(Player player) {
        return isLoaded() ? CoreRuntime.unlockedFloor(player) : 0;
    }

    public static int xp(Player player) {
        return isLoaded() ? CoreRuntime.xp(player) : 0;
    }

    public static int maxXp() {
        return isLoaded() ? CoreRuntime.maxXp() : 0;
    }

    public static boolean pointsEligible(Player player) {
        return isLoaded() && CoreRuntime.pointsEligible(player);
    }

    public static boolean pointsFull(Player player) {
        return isLoaded() && CoreRuntime.pointsFull(player);
    }

    public static int awardPoints(ServerPlayer player, int amount, UUID source) {
        return isLoaded() ? CoreRuntime.awardPoints(player, amount, source) : 0;
    }

    public static boolean isAbilityWeapon(ItemStack stack) {
        return isLoaded() && CoreRuntime.isAbilityWeapon(stack);
    }

    public static boolean isCoreBow(ItemStack stack) {
        return isLoaded() && CoreRuntime.isCoreBow(stack);
    }

    public static boolean isCoreMonster(Entity entity) {
        return isLoaded() && CoreRuntime.isCoreMonster(entity);
    }

    public static boolean isPet(Entity entity) {
        return isLoaded() && CoreRuntime.isPet(entity);
    }

    public static UUID petOwner(Entity entity) {
        return isLoaded() ? CoreRuntime.petOwner(entity) : null;
    }

    public static boolean storePet(Entity entity) {
        return isLoaded() && CoreRuntime.storePet(entity);
    }

    static List<Binding> petDeployments(MinecraftServer server, UUID owner) throws IOException {
        return CoreRuntime.petDeployments(server, owner);
    }

    static Optional<Binding> inspectPet(MinecraftServer server, Entity entity) {
        return CoreRuntime.inspectPet(server, entity);
    }

    static Recall recallPet(MinecraftServer server, Binding binding, CompoundTag token) throws IOException {
        return CoreRuntime.recallPet(server, binding, token);
    }

    static Optional<BlockPos> petRecoveryPosition(MinecraftServer server, Binding binding, CompoundTag token) throws IOException {
        return CoreRuntime.petRecoveryPosition(server, binding, token);
    }

    public static boolean grantXp(ServerPlayer player, int amount) {
        if (player == null || amount <= 0 || !isLoaded()) {
            return false;
        }
        CoreRuntime.grantXp(player, amount);
        return true;
    }

    public static LivingEntity resolveOwner(Entity entity) {
        return isLoaded() ? CoreRuntime.resolveOwner(entity) : null;
    }

    static boolean allowDamage(ServerPlayer attacker, LivingEntity target) {
        return attacker != null && target != null && SaodgApi.canHarm(attacker, target);
    }

    static boolean allowHealing(ServerPlayer healer, ServerPlayer target) {
        return healer != null && target != null
                && (healer == target ? SaodgApi.canCast(healer) : SaodgApi.canSupport(healer, target));
    }

    public static boolean allowPetDeploy(ServerPlayer owner) {
        if (owner == null || !owner.server.isSameThread() || AssetGuard.frozen(owner)) {
            return false;
        }
        if (!InstanceServiceDimension.isDungeon(owner.level().dimension()) && !SaodgApi.isManaged(owner)) {
            return true;
        }
        var service = InstanceService.find(owner.server);
        var run = service == null ? null : service.run(service.ownerOf(owner));
        return run != null && service.healthy() && run.record.phase.isCombatTimed()
                && service.canAct(owner.getUUID()) && service.encounters().legalPosition(run, owner);
    }

    private static final class CoreRuntime {
        private static boolean registered;

        static synchronized void register() {
            if (registered) {
                return;
            }
            var guards = SaoCoreApi.guards();
            guards.registerDamageGuard(SaoCoreApiBridge::allowDamage);
            guards.registerHealingGuard(SaoCoreApiBridge::allowHealing);
            guards.registerCompanionGuard(SaoCoreApiBridge::allowPetDeploy);
            guards.registerExperienceGuard((killer, victim) -> !SaoExperienceHooks.scopedEntity(victim));
            guards.registerLootGuard((victim, source) -> !SaoManagedDropHooks.isManagedEnemy(victim));
            guards.registerNativeKillLootGuard((victim, source) -> !SaoManagedDropHooks.isManagedEnemy(victim));
            MinecraftForge.EVENT_BUS.addListener(CoreRuntime::onRescue);
            MinecraftForge.EVENT_BUS.addListener(CoreRuntime::onTimeout);
            registered = true;
        }

        private static void onRescue(SaoCoreEvents.DownedRescueEvent event) {
            SaoRescueHooks.rescued(event.getRescuer(), event.getDowned());
        }

        private static void onTimeout(SaoCoreEvents.DownedTimeoutEvent event) {
            SaoRescueHooks.timedOut(event.getPlayer());
        }

        static int level(Player player) {
            return SaoCoreApi.profile().level(player);
        }

        static int profession(Player player) {
            return SaoCoreApi.profile().profession(player);
        }

        static String professionName(int profession) {
            return SaoCoreApi.profile().professionName(profession);
        }

        static boolean isDowned(Player player) {
            return SaoCoreApi.profile().isDowned(player);
        }

        static int downedTicks(Player player) { return SaoCoreApi.profile().downedTicks(player); }
        static int rescueTicks(Player player) { return SaoCoreApi.profile().rescueTicks(player); }
        static Optional<String> partyId(Player player) { return SaoCoreApi.profile().partyId(player); }
        static List<UUID> partyMembers(ServerPlayer player) { return SaoCoreApi.profile().partyMembers(player); }
        static int unlockedFloor(Player player) { return SaoCoreApi.profile().unlockedFloor(player); }
        static int xp(Player player) { return SaoCoreApi.profile().xp(player); }
        static int maxXp() { return SaoCoreApi.profile().maxXp(); }
        static boolean pointsEligible(Player player) { return SaoCoreApi.profile().pointsEligible(player); }
        static boolean pointsFull(Player player) { return SaoCoreApi.profile().pointsFull(player); }
        static int awardPoints(ServerPlayer player, int amount, UUID source) { return SaoCoreApi.profile().awardPoints(player, amount, source); }
        static boolean isAbilityWeapon(ItemStack stack) { return SaoCoreApi.combatRules().isAbilityWeapon(stack); }
        static boolean isCoreBow(ItemStack stack) { return SaoCoreApi.combatRules().isCoreBow(stack); }
        static boolean isCoreMonster(Entity entity) { return SaoCoreApi.combatRules().isCoreMonster(entity); }
        static boolean isPet(Entity entity) { return SaoCoreApi.combatRules().isPet(entity); }
        static UUID petOwner(Entity entity) { return SaoCoreApi.combatRules().petOwner(entity); }
        static boolean storePet(Entity entity) { return SaoCoreApi.combatRules().storePet(entity, true); }

        static List<Binding> petDeployments(MinecraftServer server, UUID owner) throws IOException {
            return SaoCoreApi.petRecovery().deployments(server, owner).stream().map(CoreRuntime::binding).toList();
        }

        static Optional<Binding> inspectPet(MinecraftServer server, Entity entity) {
            return SaoCoreApi.petRecovery().inspect(server, entity).map(CoreRuntime::binding);
        }

        static Recall recallPet(MinecraftServer server, Binding binding, CompoundTag token) throws IOException {
            return switch (SaoCoreApi.petRecovery().recall(server, deployment(binding, token))) {
                case CONFIRMED -> Recall.CONFIRMED;
                case WAITING -> Recall.WAITING;
                case CONFLICT -> Recall.CONFLICT;
            };
        }

        static Optional<BlockPos> petRecoveryPosition(MinecraftServer server, Binding binding, CompoundTag token) throws IOException {
            return SaoCoreApi.petRecovery().recoveryPosition(server, deployment(binding, token))
                    .filter(position -> position.lastDimension().filter(InstanceServiceDimension::isDungeonId).isPresent()
                            || position.deploymentDimension().filter(InstanceServiceDimension::isDungeonId).isPresent())
                    .map(PetRecoveryApi.LastPosition::position);
        }

        private static Binding binding(PetRecoveryApi.Deployment deployment) {
            return SaoCompanions.binding(deployment.owner(), deployment.record(), deployment.nonce(), deployment.entity(), deployment.entityType());
        }

        private static PetRecoveryApi.Deployment deployment(Binding binding, CompoundTag token) {
            return new PetRecoveryApi.Deployment(binding.owner(), token.getUUID("record"), token.getUUID("deployment"),
                    binding.entity(), new ResourceLocation(binding.entityType()));
        }

        static void grantXp(ServerPlayer player, int amount) {
            SaoCoreApi.profile().grantXp(player, amount);
        }

        static LivingEntity resolveOwner(Entity entity) {
            return SaoCoreApi.combatRules().resolveOwner(entity);
        }
    }

    private SaoCoreApiBridge() {}
}
