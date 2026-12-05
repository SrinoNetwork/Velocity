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

import com.velocitypowered.proxy.protocol.MinecraftPacket;
import com.velocitypowered.proxy.protocol.packet.PluginMessagePacket;
import io.netty.buffer.Unpooled;
import java.util.List;
import org.junit.jupiter.api.Test;

class SeamlessSwitchStateTest {

  private static PluginMessagePacket brand() {
    return new PluginMessagePacket("minecraft:brand", Unpooled.buffer().writeByte(0));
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
}
