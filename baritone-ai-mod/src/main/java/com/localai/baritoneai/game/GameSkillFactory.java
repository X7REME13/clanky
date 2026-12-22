package com.localai.baritoneai.game;

import com.localai.baritoneai.core.Body;
import com.localai.baritoneai.core.Journal;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.Skill;
import com.localai.baritoneai.core.Travel;
import com.localai.baritoneai.game.skills.BoatSkill;
import com.localai.baritoneai.game.skills.ChestSkill;
import com.localai.baritoneai.game.skills.CookSkill;
import com.localai.baritoneai.game.skills.CraftSkill;
import com.localai.baritoneai.game.skills.FollowSkill;
import com.localai.baritoneai.game.skills.GatherSkill;
import com.localai.baritoneai.game.skills.GraveSkill;
import com.localai.baritoneai.game.skills.HuntSkill;
import com.localai.baritoneai.game.skills.MarkBedSkill;
import com.localai.baritoneai.game.skills.ShelterSkill;
import com.localai.baritoneai.game.skills.SleepSkill;
import com.localai.baritoneai.game.skills.SurfaceSkill;
import com.localai.baritoneai.game.skills.WaitSkill;

/** Convierte cada orden en la habilidad del juego que la cumple. */
public class GameSkillFactory implements Skill.Factory {
    /** Radio de llegada para destinos intermedios (no el final). */
    private static final int WAYPOINT_ARRIVAL = 8;

    private final GameContext ctx;
    private final Body body;
    private final Journal journal;

    public GameSkillFactory(GameContext ctx, Body body, Journal journal) {
        this.ctx = ctx;
        this.body = body;
        this.journal = journal;
    }

    @Override
    public Skill create(Order order) {
        return switch (order.type()) {
            case VIAJAR, VIAJAR_ROMPIENDO -> {
                boolean goal = order.x() == ctx.memory.targetX() && order.z() == ctx.memory.targetZ();
                yield new Travel(order, body, ctx.memory, journal, goal ? ctx.memory.arrivalRadius : WAYPOINT_ARRIVAL);
            }
            case CAZAR -> new HuntSkill(ctx, order);
            case MADERA, PIEDRA, MINAR -> new GatherSkill(ctx, order);
            case COCINAR -> new CookSkill(ctx, order);
            case BARCO -> new BoatSkill(ctx, order);
            case COFRE -> new ChestSkill(ctx, order);
            case CRAFTEAR -> new CraftSkill(ctx, order);
            case DORMIR -> new SleepSkill(ctx, order);
            case MARCAR_CAMA -> new MarkBedSkill(ctx, order);
            case REFUGIO -> new ShelterSkill(ctx, order);
            case TUMBA -> new GraveSkill(ctx, order);
            case ACOMPANAR -> new FollowSkill(ctx, order);
            case SUBIR -> new SurfaceSkill(ctx, order);
            case ESPERAR -> new WaitSkill(ctx, order);
        };
    }
}
