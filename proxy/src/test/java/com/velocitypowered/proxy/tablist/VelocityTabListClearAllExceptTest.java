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

package com.velocitypowered.proxy.tablist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.velocitypowered.api.util.GameProfile;
import com.velocitypowered.proxy.connection.MinecraftConnection;
import com.velocitypowered.proxy.connection.client.ConnectedPlayer;
import com.velocitypowered.proxy.protocol.packet.RemovePlayerInfoPacket;
import com.velocitypowered.proxy.protocol.packet.UpsertPlayerInfoPacket;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Srino: a switch without JoinGame and Respawn must not remove the player's own tab entry (the
 * client's player caches it and reads its game mode from it, spectator noclip).
 */
class VelocityTabListClearAllExceptTest {

  private static void add(VelocityTabList tab, UUID uuid, String name) {
    UpsertPlayerInfoPacket.Entry entry = new UpsertPlayerInfoPacket.Entry(uuid);
    entry.setProfile(new GameProfile(uuid, name, List.of()));
    tab.processUpdate(new UpsertPlayerInfoPacket(
        EnumSet.of(UpsertPlayerInfoPacket.Action.ADD_PLAYER), List.of(entry)));
  }

  @Test
  void keepsOwnEntryAndRemovesTheOthers() {
    MinecraftConnection connection = mock(MinecraftConnection.class);
    ConnectedPlayer player = mock(ConnectedPlayer.class);
    when(player.getConnection()).thenReturn(connection);
    VelocityTabList tab = new VelocityTabList(player);
    UUID self = UUID.randomUUID();
    UUID other = UUID.randomUUID();
    UUID npc = UUID.randomUUID();
    add(tab, self, "Self");
    add(tab, other, "Other");
    add(tab, npc, "Npc");

    tab.clearAllExcept(self);

    ArgumentCaptor<RemovePlayerInfoPacket> sent = ArgumentCaptor.forClass(RemovePlayerInfoPacket.class);
    verify(connection).delayedWrite(sent.capture());
    assertEquals(Set.of(other, npc), Set.copyOf(sent.getValue().getProfilesToRemove()));
    assertTrue(tab.containsEntry(self));
    assertFalse(tab.containsEntry(other));
    assertFalse(tab.containsEntry(npc));
  }

  @Test
  void onlyOwnEntrySendsNothing() {
    MinecraftConnection connection = mock(MinecraftConnection.class);
    ConnectedPlayer player = mock(ConnectedPlayer.class);
    when(player.getConnection()).thenReturn(connection);
    VelocityTabList tab = new VelocityTabList(player);
    UUID self = UUID.randomUUID();
    add(tab, self, "Self");

    tab.clearAllExcept(self);

    verify(connection, never()).delayedWrite(any());
    assertTrue(tab.containsEntry(self));
  }
}
