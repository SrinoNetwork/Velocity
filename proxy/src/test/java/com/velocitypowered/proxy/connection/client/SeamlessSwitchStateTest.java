/*
 * Copyright (C) 2026 Velocity Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.velocitypowered.proxy.connection.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.proxy.connection.registry.DimensionInfo;
import com.velocitypowered.proxy.protocol.MinecraftPacket;
import com.velocitypowered.proxy.protocol.ProtocolUtils;
import com.velocitypowered.proxy.protocol.packet.JoinGamePacket;
import com.velocitypowered.proxy.protocol.packet.PluginMessagePacket;
import com.velocitypowered.proxy.protocol.packet.RespawnPacket;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.List;
import org.junit.jupiter.api.Test;

class SeamlessSwitchStateTest {

  private static PluginMessagePacket brand() {
    return new PluginMessagePacket("minecraft:brand", Unpooled.buffer().writeByte(0));
  }

  private static JoinGamePacket joinGame(int entityId, String levelName) {
    JoinGamePacket join = new JoinGamePacket();
    join.setEntityId(entityId);
    join.setDimension(0);
    join.setDimensionInfo(new DimensionInfo("", levelName, false, false, ProtocolVersion.MINECRAFT_26_1));
    return join;
  }

  @Test
  void reconfigurationDropsStaleSeamlessJoin() {
    SeamlessSwitchState state = new SeamlessSwitchState();
    PluginMessagePacket packet = brand();
    state.setDeferredForJoin(List.of(packet));

    // the seamless target was lost before its JoinGame, the next switch reconfigures the client
    state.onClientReconfigure();

    assertNull(state.takeDeferredForJoin());
    assertEquals(0, packet.refCnt());
  }

  @Test
  void newSeamlessJoinReleasesOldOne() {
    SeamlessSwitchState state = new SeamlessSwitchState();
    PluginMessagePacket old = brand();
    PluginMessagePacket next = brand();
    state.setDeferredForJoin(List.of(old));
    List<MinecraftPacket> nextList = List.of(next);
    state.setDeferredForJoin(nextList);

    assertEquals(0, old.refCnt());
    assertSame(nextList, state.takeDeferredForJoin());
    assertEquals(1, next.refCnt());
    next.release();
  }

  @Test
  void tracksSelfAttributesAndResetsToPlayerDefaults() {
    SeamlessPacketIds ids = SeamlessPacketIds.forVersion(ProtocolVersion.MINECRAFT_26_1);
    SeamlessSwitchState state = new SeamlessSwitchState();
    state.onClientJoinGame(joinGame(42, "minecraft:overworld"));

    // Other entity's attributes are ignored.
    ByteBuf other = Unpooled.buffer();
    ProtocolUtils.writeVarInt(other, ids.updateAttributes());
    ProtocolUtils.writeVarInt(other, 99);
    ProtocolUtils.writeVarInt(other, 1);
    ProtocolUtils.writeVarInt(other, 5); // block_break_speed
    other.writeDouble(0.0);
    ProtocolUtils.writeVarInt(other, 0);
    state.trackClientbound(other, ids);
    other.release();
    assertTrue(state.attributes().isEmpty());

    // Self attributes (including transient modifiers like Nexo's -1.0 block_break_speed) are tracked
    // with their vanilla player default base values.
    ByteBuf self = Unpooled.buffer();
    ProtocolUtils.writeVarInt(self, ids.updateAttributes());
    ProtocolUtils.writeVarInt(self, 42);
    ProtocolUtils.writeVarInt(self, 2);
    // block_break_speed (id 5): default 1.0, modified with a -1.0 multiply_total modifier
    ProtocolUtils.writeVarInt(self, 5);
    self.writeDouble(0.25);
    ProtocolUtils.writeVarInt(self, 1);
    ProtocolUtils.writeString(self, "nexo:breaker");
    self.writeDouble(-1.0);
    ProtocolUtils.writeVarInt(self, 2);
    // block_interaction_range (id 6): default 4.5
    ProtocolUtils.writeVarInt(self, 6);
    self.writeDouble(0.0);
    ProtocolUtils.writeVarInt(self, 0);
    state.trackClientbound(self, ids);
    self.release();

    assertEquals(2, state.attributes().size());
    assertEquals(1.0, state.attributes().get(5));
    assertEquals(4.5, state.attributes().get(6));

    // Same-backend world change keeps attributes; cross-backend switch clears them.
    state.onSwitchWithoutJoinGame(false);
    assertEquals(2, state.attributes().size());
    state.onSwitchWithoutJoinGame(true);
    assertTrue(state.attributes().isEmpty());
  }

  @Test
  void attributeDefaultsFollowTheIdsOfEachVersion() {
    record Ids(ProtocolVersion version, int gravity, int maxHealth, int movementSpeed, int scale,
        int sneakingSpeed, int last) {}

    for (Ids want : List.of(
        new Ids(ProtocolVersion.MINECRAFT_1_21_4, 13, 18, 21, 24, 25, 31),
        new Ids(ProtocolVersion.MINECRAFT_1_21_11, 14, 19, 22, 25, 26, 34),
        new Ids(ProtocolVersion.MINECRAFT_26_1, 14, 19, 22, 25, 26, 34),
        new Ids(ProtocolVersion.MINECRAFT_26_2, 18, 23, 26, 30, 31, 39),
        new Ids(ProtocolVersion.MINECRAFT_26_3, 18, 23, 26, 30, 31, 39),
        new Ids(ProtocolVersion.MINECRAFT_26_4_1, 18, 23, 26, 30, 31, 39))) {
      SeamlessPacketIds ids = SeamlessPacketIds.forVersion(want.version());
      String name = want.version().toString();
      assertEquals(0.08, ids.defaultPlayerAttributeBase(want.gravity(), -1), name);
      assertEquals(20.0, ids.defaultPlayerAttributeBase(want.maxHealth(), -1), name);
      assertEquals(0.10000000149011612, ids.defaultPlayerAttributeBase(want.movementSpeed(), -1),
          name);
      assertEquals(1.0, ids.defaultPlayerAttributeBase(want.scale(), -1), name);
      assertEquals(0.3, ids.defaultPlayerAttributeBase(want.sneakingSpeed(), -1), name);
      assertEquals(want.last() + 1, ids.attributeDefaults().length, name);
    }
  }

  @Test
  void respawnAlwaysClearsClientWorldState() {
    SeamlessPacketIds ids = SeamlessPacketIds.forVersion(ProtocolVersion.MINECRAFT_26_1);
    SeamlessSwitchState state = new SeamlessSwitchState();
    state.onClientJoinGame(joinGame(42, "minecraft:the_nether"));

    ByteBuf chunk = Unpooled.buffer();
    ProtocolUtils.writeVarInt(chunk, ids.levelChunkWithLight());
    chunk.writeInt(1);
    chunk.writeInt(2);
    state.trackClientbound(chunk, ids);
    chunk.release();

    ByteBuf attr = Unpooled.buffer();
    ProtocolUtils.writeVarInt(attr, ids.updateAttributes());
    ProtocolUtils.writeVarInt(attr, 42);
    ProtocolUtils.writeVarInt(attr, 1);
    ProtocolUtils.writeVarInt(attr, 5);
    attr.writeDouble(1.0);
    ProtocolUtils.writeVarInt(attr, 0);
    state.trackClientbound(attr, ids);
    attr.release();

    RespawnPacket sameLevelRespawn =
        RespawnPacket.fromJoinGame(joinGame(42, "minecraft:the_nether"));
    state.onClientRespawn(sameLevelRespawn);

    assertTrue(state.chunks().isEmpty());
    assertTrue(state.attributes().isEmpty());
  }
}
