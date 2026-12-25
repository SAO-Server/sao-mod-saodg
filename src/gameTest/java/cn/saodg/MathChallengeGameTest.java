package cn.saodg;

import cn.saodg.application.*;
import cn.saodg.domain.layout.*;
import cn.saodg.domain.puzzle.MathChallenge;
import cn.saodg.domain.reward.*;
import cn.saodg.infrastructure.persistence.*;
import cn.saodg.platform.forge.*;
import cn.saodg.platform.forge.entity.DungeonMathNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.gametest.*;
import java.util.*;

@GameTestHolder("saodg_math")
@PrefixGameTestTemplate(false)
public final class MathChallengeGameTest {
    @GameTest(template="empty",batch="math_traversal",timeoutTicks=6000)
    public static void refinedTheatreActuallyLoadsAndWalks(GameTestHelper helper) {
        for (var block : List.of(net.minecraft.world.level.block.Blocks.LODESTONE, net.minecraft.world.level.block.Blocks.GILDED_BLACKSTONE)) {
            helper.assertTrue(net.minecraft.world.level.block.Block.isShapeFullBlock(block.defaultBlockState().getCollisionShape(helper.getLevel(),helper.absolutePos(BlockPos.ZERO))), "Authoring marker collision mapping must match the actual 1.20.1 registry");
        }
        if (InstanceService.require(helper.getLevel().getServer()).content().rooms().values().stream().noneMatch(r -> r.puzzle().equals("math"))) {
            helper.succeed(); return;
        }
        RoomTraversalGameTest.traverse(helper, room -> room.puzzle().equals("math"));
    }
    @GameTest(template="empty",batch="math_runtime",timeoutTicks=12000)
    public static void twoPeersAnswerSharedQuestionsAndConcurrentInstanceStaysIsolated(GameTestHelper helper) throws Exception {
        var server=helper.getLevel().getServer(); var service=InstanceService.require(server);
        var snapshot=service.content(); var dungeon=snapshot.dungeons().get("saodg:ruins_01");
        if (snapshot.pool(dungeon).stream().noneMatch(t -> snapshot.rooms().get(t.id()).puzzle().equals("math"))) {
            helper.succeed(); return;
        }
        long chosen=-1;
        for(long candidate=0;candidate<1000;candidate++) {
            var layout=new LayoutGenerator().generate(candidate,snapshot.hash(),dungeon.sequences().get("trial"),snapshot.pool(dungeon));
            if(layout.rooms().stream().anyMatch(room->snapshot.rooms().get(room.definitionId()).puzzle().equals("math"))){chosen=candidate;break;}
        }
        helper.assertTrue(chosen>=0,"Random production pool must select the new room");
        final long seed=chosen;
        boolean enabled=SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get(),rewards=SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get();
        int budget=SaodgConfig.BLOCK_BUDGET.get(), timeout=SaodgConfig.GENERATION_TIMEOUT_TICKS.get();
        var keepInventory=helper.getLevel().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY);
        boolean previousKeep=keepInventory.get();keepInventory.set(true,server);
        SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(true);SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(false);
        SaodgConfig.BLOCK_BUDGET.set(8192);SaodgConfig.GENERATION_TIMEOUT_TICKS.set(12000);
        var a=CombatGameTest.portalPeer(helper,helper.absolutePos(new BlockPos(2,2,2)));
        var b=CombatGameTest.portalPeer(helper,helper.absolutePos(new BlockPos(4,2,2)));
        var outsider=CombatGameTest.portalPeer(helper,helper.absolutePos(new BlockPos(6,2,2)));
        var actors=List.of(a,b,outsider);
        var lobby=service.createLobby(a.player(),"trial");service.invite(a.player(),b.player());service.joinLobby(b.player(),a.player().getUUID());
        lobby=service.lobbyFor(a.player().getUUID());service.confirm(a.player(),lobby.revision());service.confirm(b.player(),lobby.revision());
        UUID first=service.startLobby(a.player(),lobby.revision(),seed);
        UUID[] second={null}; int[] stage={0}; DungeonMathNpc[] firstNpc={null};
        Runnable restore=()->{keepInventory.set(previousKeep,server);SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(enabled);SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(rewards);SaodgConfig.BLOCK_BUDGET.set(budget);SaodgConfig.GENERATION_TIMEOUT_TICKS.set(timeout);actors.forEach(actor->{server.getPlayerList().remove(actor.player());actor.channel().close();});};
        helper.onEachTick(()->{
            if(server.getTickCount()%5!=0)return;
            try {
                var run=service.run(first);
                if(stage[0]==5) {
                    if(run==null && service.run(second[0])==null){helper.assertTrue(firstNpc[0].isRemoved(),"Bound NPC must be removed with its run");restore.run();helper.succeed();}return;
                }
                if(run==null || !run.record.phase.isCombatTimed())return;
                var placed=run.layout.rooms().stream().filter(room->run.snapshot.rooms().get(room.definitionId()).puzzle().equals("math")).findFirst().orElseThrow();
                var definition=run.snapshot.rooms().get(placed.definitionId());
                if(stage[0]==0){for(var actor:List.of(a,b)){service.teleportToRoom(run,actor.player(),placed.index());service.encounters().authorizedSkillLocation(run,actor.player());}stage[0]=1;return;}
                var state=run.record.mathChallenges.get(placed.index());if(state==null)return;
                approach(service,run,a.player(),placed);approach(service,run,b.player(),placed);
                var at=StructurePlacer.world(run.record.slot,placed,definition,definition.mathNpc());
                var npc=a.player().serverLevel().getEntitiesOfClass(DungeonMathNpc.class,new net.minecraft.world.phys.AABB(at).inflate(2)).stream().filter(value->service.encounters().math().owns(value)).findFirst().orElseThrow();
                if(stage[0]==1){
                    firstNpc[0]=npc;
                    helper.assertTrue(npc.talk(a.player(),InteractionHand.MAIN_HAND).consumesAction(),"Right-click must open the chat question without a trade GUI");
                    helper.assertTrue(!npc.talk(outsider.player(),InteractionHand.MAIN_HAND).consumesAction(),"Foreign member must not interact");
                    var forged=SaodgRegistries.MATH_NPC.get().create(a.player().serverLevel());forged.bind(first,placed.index());forged.moveTo(npc.position());
                    helper.assertTrue(!service.encounters().math().owns(forged) && !service.encounters().math().talk(a.player(),forged),"Copied binding cannot impersonate the registered NPC");
                    long revision=state.revision();
                    var origin=StructurePlacer.world(run.record.slot,placed,definition,new Point(24,5,13));
                    var old=a.player().serverLevel().getBlockState(origin);a.player().serverLevel().setBlock(origin,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),2);
                    try{helper.assertTrue(command(service,a.player(),first,placed.index(),revision,"0")==0,"Wall must block remote chat answer");}
                    finally{a.player().serverLevel().setBlock(origin,old,2);}
                    service.teleportToRoom(run,a.player(),placed.index());
                    helper.assertTrue(command(service,a.player(),first,placed.index(),revision,"0")==0 && state.revision()==revision,"Remote answer rejected without mutation");
                    approach(service,run,a.player(),placed);
                    for(int q=0;q<3;q++){
                        var member=q%2==0?a.player():b.player();long before=state.revision();int answer=state.questions().get(q).answer();
                        helper.assertTrue(command(service,member,first,placed.index(),before,""+answer)==1,"Valid chat command should answer server-selected question");
                        helper.assertTrue(command(service,b.player(),first,placed.index(),before,""+answer)==0,"Simultaneous old question must be rejected");
                    }
                    helper.assertTrue(state.completed() && state.awaitingBonus() && run.record.completed.contains(placed.index()) && state.bonuses()==0,"Third basic question clears independently from bonus");
                    command(service,a.player(),first,placed.index(),state.revision(),"continue");
                    command(service,a.player(),first,placed.index(),state.revision(),""+((state.questions().get(3).answer()+1)%3));
                    command(service,b.player(),first,placed.index(),state.revision(),""+state.questions().get(4).answer());
                    helper.assertTrue(state.finished() && state.bonuses()==1 && run.record.mathBonuses()==1 && run.record.completed.contains(placed.index()),"Incorrect integral still permits one ODE bonus without losing clear");
                    var loaded=RunRecord.load(run.record.save());var restored=loaded.mathChallenges.get(placed.index());
                    helper.assertTrue(restored.state().equals(state.state()) && restored.questions().equals(state.questions()),"Journal reload preserves question/option selection, bonus and revision");
                    var corrupted=run.record.save();var list=corrupted.getList("math_challenges",Tag.TAG_COMPOUND);list.add(list.getCompound(0).copy());
                    boolean rejected=false;try{RunRecord.load(corrupted);}catch(java.io.IOException expected){rejected=true;}
                    helper.assertTrue(rejected,"Duplicate room bonus/session entry must fail closed");
                    var other=service.createLobby(outsider.player(),"trial");service.confirm(outsider.player(),other.revision());
                    second[0]=service.startLobby(outsider.player(),other.revision(),seed);stage[0]=2;return;
                }
                var other=service.run(second[0]);if(other==null||!other.record.phase.isCombatTimed())return;
                var otherRoom=other.layout.rooms().stream().filter(room->other.snapshot.rooms().get(room.definitionId()).puzzle().equals("math")).findFirst().orElseThrow();
                if(stage[0]==2){service.teleportToRoom(other,outsider.player(),otherRoom.index());service.encounters().authorizedSkillLocation(other,outsider.player());stage[0]=3;return;}
                var otherState=other.record.mathChallenges.get(otherRoom.index());if(otherState==null)return;
                approach(service,other,outsider.player(),otherRoom);
                helper.assertTrue(otherState.question()==0 && otherState.bonuses()==0 && !otherState.questions().equals(state.questions()),"Concurrent instance samples independent questions and starts unsolved");
                helper.assertTrue(command(service,outsider.player(),first,placed.index(),state.revision(),"0")==0 && otherState.question()==0,"Other run chat link must not mutate either session");
                for(int q=0;q<3;q++)command(service,outsider.player(),second[0],otherRoom.index(),otherState.revision(),""+otherState.questions().get(q).answer());
                command(service,outsider.player(),second[0],otherRoom.index(),otherState.revision(),"skip");
                helper.assertTrue(otherState.finished()&&otherState.completed()&&otherState.bonuses()==0&&state.bonuses()==1,"Skip preserves base clear and the other run's independent reward");
                service.abort(first,"math_fixture_complete");service.abort(second[0],"math_fixture_complete");stage[0]=5;
            }catch(Exception error){try{if(service.run(first)!=null)service.abort(first,"math_fixture_failed");if(second[0]!=null&&service.run(second[0])!=null)service.abort(second[0],"math_fixture_failed");}catch(Exception cleanup){error.addSuppressed(cleanup);}restore.run();throw new GameTestAssertException("Math runtime: "+error);}
        });
    }
    private static void approach(InstanceService service,InstanceService.RuntimeRun run,ServerPlayer player,Layout.PlacedRoom room){
        var definition=run.snapshot.rooms().get(room.definitionId());var at=StructurePlacer.world(run.record.slot,room,definition,new Point(24,4,14));
        player.teleportTo(player.serverLevel(),at.getX()+.5,at.getY(),at.getZ()+.5,180,0);service.encounters().authorizedSkillLocation(run,player);
    }
    private static int command(InstanceService service,ServerPlayer player,UUID run,int room,long revision,String choice){
        return player.server.getCommands().performPrefixedCommand(player.createCommandSourceStack(),"saodg math "+run+" "+room+" "+revision+" "+choice);
    }
    @GameTest(template="empty",batch="math_rewards",timeoutTicks=500)
    public static void mathXpUsesEligibilityFrozenOfferAndIdempotentPlayerSave(GameTestHelper helper) throws Exception {
        var server=helper.getLevel().getServer();var actor=CombatGameTest.portalPeer(helper,helper.absolutePos(new BlockPos(2,2,2)));var player=actor.player();
        try{
            for(int count=1;count<=2;count++){
                var state=new CompoundTag();state.put("rewards",new ListTag());state.put("outbox",new ListTag());
                var disk=new AtomicNbtStore(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("data/math_reward_"+UUID.randomUUID()+".nbt"));
                var owner=new NativeRewardTransactionPort(PlayerSaveBarrier.nativeFiles(server));
                var rewards=new RewardService(server,state,()->disk.save(state),()->true,owner);
                UUID ineligible=UUID.randomUUID();var evidence=Map.of(player.getUUID(),new RewardService.Evidence(1000,1),ineligible,new RewardService.Evidence(0,0));
                var completion=new RewardService.Completion(UUID.randomUUID(),"saodg:ruins_01","trial","math",300,1000,evidence,0,count);
                var profile=new RewardProfile("math-test",List.of(),List.of(new RewardProfile.Chest("common",0,0,List.of())));
                rewards.prepareCompletionForPort(completion,profile,owner.id(),true);
                var offer=rewards.offers(player.getUUID()).stream().filter(value->value.kind()==RewardOperation.Kind.BASE).findFirst().orElseThrow();
                long xp=120+count*30;helper.assertTrue(offer.choices().get("base").dungeonXp()==xp&&rewards.offers(ineligible).isEmpty(),"Only eligible members receive base plus correct-answer bonus");
                long before=NativeRewardTransactionPort.dungeonData(player).getCompound("progress").getLong("dungeon_xp");
                helper.assertTrue(rewards.claim(player,offer.id(),"base",0).status()==RewardService.Status.APPLIED,"Use actual player-save reward transaction");
                var saved=disk.load();var restored=new RewardService(server,saved,()->disk.save(saved),()->true,owner);restored.prepareCompletionForPort(completion,profile,owner.id(),true);
                for(int i=0;i<5;i++)helper.assertTrue(restored.claim(player,offer.id(),"base",0).status()==RewardService.Status.ALREADY_APPLIED,"Replayed bonus claim must not pay twice");
                helper.assertTrue(NativeRewardTransactionPort.dungeonData(player).getCompound("progress").getLong("dungeon_xp")==before+xp,"Journal reload pays exact fixed XP once");
                boolean conflict=false;try{restored.prepareCompletionForPort(new RewardService.Completion(completion.runId(),completion.dungeon(),completion.difficulty(),completion.contentHash(),completion.score(),completion.elapsed(),evidence,0,count==1?2:1),profile,owner.id(),true);}catch(IllegalStateException expected){conflict=true;}
                helper.assertTrue(conflict,"Reward fingerprint binds math count");
            }
            helper.succeed();
        }finally{server.getPlayerList().remove(player);actor.channel().close();}
    }
}
