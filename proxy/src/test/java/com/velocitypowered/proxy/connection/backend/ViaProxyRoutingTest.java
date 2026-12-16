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

package com.velocitypowered.proxy.connection.backend;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.velocitypowered.api.network.HandshakeIntent;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.server.ServerInfo;
import com.velocitypowered.api.proxy.server.ViaProxyRoute;
import com.velocitypowered.proxy.VelocityServer;
import com.velocitypowered.proxy.config.PlayerInfoForwarding;
import com.velocitypowered.proxy.connection.ConnectionTypes;
import com.velocitypowered.proxy.connection.MinecraftConnection;
import com.velocitypowered.proxy.connection.client.ConnectedPlayer;
import com.velocitypowered.proxy.connection.client.SeamlessPacketIds;
import com.velocitypowered.proxy.protocol.ProtocolUtils;
import com.velocitypowered.proxy.protocol.packet.HandshakePacket;
import com.velocitypowered.proxy.server.VelocityRegisteredServer;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.net.InetSocketAddress;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ViaProxyRoutingTest {

  private static VelocityServerConnection newConnection(VelocityServer server,
      String serverName, String host, int port) {
    return newConnection(server, serverName, host, port, ProtocolVersion.MINECRAFT_1_21_4);
  }

  private static VelocityServerConnection newConnection(VelocityServer server,
      String serverName, String host, int port, ProtocolVersion clientVersion) {
    ServerInfo info = new ServerInfo(serverName, InetSocketAddress.createUnresolved(host, port));
    ConnectedPlayer player = mock(ConnectedPlayer.class);
    MinecraftConnection playerConn = mock(MinecraftConnection.class);
    when(player.getConnection()).thenReturn(playerConn);
    when(playerConn.getType()).thenReturn(ConnectionTypes.VANILLA);
    when(playerConn.getProtocolVersion()).thenReturn(clientVersion);
    VelocityRegisteredServer registeredServer = new VelocityRegisteredServer(server, info);
    return new VelocityServerConnection(registeredServer, null, player, server);
  }

  @Test
  void unroutedPaperServerSendsUnmodifiedVhost() {
    VelocityServer server = mock(VelocityServer.class);
    when(server.getViaProxyRoute("lobby-1")).thenReturn(Optional.empty());

    VelocityServerConnection conn = newConnection(server, "lobby-1", "10.0.0.10", 25565);

    assertEquals("play.srino.net",
        conn.resolveHandshakeServerAddress(PlayerInfoForwarding.MODERN, "play.srino.net"));
    assertEquals("play.srino.net",
        conn.resolveHandshakeServerAddress(PlayerInfoForwarding.NONE, "play.srino.net"));
  }

  @Test
  void viaProxyRoutedServerAppendsInternalTargetAndVersion() {
    VelocityServer server = mock(VelocityServer.class);
    ViaProxyRoute route = new ViaProxyRoute("10.42.1.15:25565", "26.4");
    when(server.getViaProxyRoute("minestom-a")).thenReturn(Optional.of(route));

    VelocityServerConnection conn = newConnection(
        server, "minestom-a", "viaproxy.modes.svc.cluster.local", 25565);

    String expected = "play.srino.net\u000710.42.1.15:25565\u000726.4";
    assertEquals(InetSocketAddress.createUnresolved("viaproxy.modes.svc.cluster.local", 25565),
        conn.resolveConnectAddress());
    assertEquals(expected,
        conn.resolveHandshakeServerAddress(PlayerInfoForwarding.MODERN, "play.srino.net"));
    assertEquals(expected,
        conn.resolveHandshakeServerAddress(PlayerInfoForwarding.NONE, "play.srino.net"));
  }

  @Test
  void matchingClientVersionBypassesViaProxyDirectlyToBackend() {
    VelocityServer server = mock(VelocityServer.class);
    ViaProxyRoute route = new ViaProxyRoute("10.42.1.15:25565", "26.4");
    when(server.getViaProxyRoute("minestom-a")).thenReturn(Optional.of(route));

    VelocityServerConnection nativeConn = newConnection(
        server, "minestom-a", "viaproxy.modes.svc.cluster.local", 25565,
        ProtocolVersion.MINECRAFT_26_4);
    assertEquals(InetSocketAddress.createUnresolved("10.42.1.15", 25565),
        nativeConn.resolveConnectAddress());
    assertEquals("play.srino.net",
        nativeConn.resolveHandshakeServerAddress(PlayerInfoForwarding.MODERN, "play.srino.net"));

    // Newer or older versions still go through shared ViaProxy
    VelocityServerConnection newerConn = newConnection(
        server, "minestom-a", "viaproxy.modes.svc.cluster.local", 25565,
        ProtocolVersion.MINECRAFT_26_4_1);
    assertEquals(InetSocketAddress.createUnresolved("viaproxy.modes.svc.cluster.local", 25565),
        newerConn.resolveConnectAddress());
    assertEquals("play.srino.net\u000710.42.1.15:25565\u000726.4",
        newerConn.resolveHandshakeServerAddress(PlayerInfoForwarding.MODERN, "play.srino.net"));
  }

  @Test
  void viaProxyFormatSanitizesClientInjectedDelimitersAndEnforcesMaxLength() {
    ViaProxyRoute route = new ViaProxyRoute("minestom-a:25565", "26.4");

    // Client tries to inject a different ViaProxy target via \u0007
    assertEquals("evil.example\u0007minestom-a:25565\u000726.4",
        route.formatHandshakeAddress("evil.example\u0007127.0.0.1:3306\u000726.4"));
    // Client includes a 26.4 query string or NUL byte
    assertEquals("play.srino.net\u0007minestom-a:25565\u000726.4",
        route.formatHandshakeAddress("play.srino.net?_o=other:25565"));
    assertEquals("play.srino.net\u0007minestom-a:25565\u000726.4",
        route.formatHandshakeAddress("play.srino.net\0FORGE"));

    // Very long client vhost is trimmed so total stays within 255 chars for pre-26.4 clients
    String longVhost = "a".repeat(250);
    String formatted = route.formatHandshakeAddress(longVhost);
    assertEquals(ViaProxyRoute.MAX_HANDSHAKE_LENGTH, formatted.length());
    String[] parts = formatted.split("\u0007", -1);
    assertEquals(3, parts.length);
    assertEquals("minestom-a:25565", parts[1]);
    assertEquals("26.4", parts[2]);
  }

  @Test
  void handshakePacketWireRoundTripPreservesInternalDelimiterAcrossVersions() {
    ViaProxyRoute route = new ViaProxyRoute("10.42.1.15:25565", "26.4");
    String address = route.formatHandshakeAddress("play.srino.net");
    assertTrue(address.length() <= ViaProxyRoute.MAX_HANDSHAKE_LENGTH);

    ProtocolVersion[] versions = {
        ProtocolVersion.MINECRAFT_1_21_4,
        ProtocolVersion.MINECRAFT_26_1,
        ProtocolVersion.MINECRAFT_26_4,
        ProtocolVersion.MINECRAFT_26_4_1
    };
    for (ProtocolVersion version : versions) {
      HandshakePacket out = new HandshakePacket();
      out.setProtocolVersion(version);
      out.setServerAddress(address);
      out.setPort(25565);
      out.setIntent(HandshakeIntent.LOGIN);

      ByteBuf buf = Unpooled.buffer();
      try {
        out.encode(buf, ProtocolUtils.Direction.SERVERBOUND, version);
        HandshakePacket in = new HandshakePacket();
        in.decode(buf, ProtocolUtils.Direction.SERVERBOUND, version);

        assertEquals(version, in.getProtocolVersion());
        assertEquals(address, in.getServerAddress());
        assertArrayEquals(new String[]{"play.srino.net", "10.42.1.15:25565", "26.4"},
            in.getServerAddress().split("\u0007"));
      } finally {
        buf.release();
      }
    }
  }

  @Test
  void viaProxyRoutesParseAndDynamicLifecycle() {
    ViaProxyRoutes routes = ViaProxyRoutes.parse(
        "minestom-a=10.42.1.15:25565@26.4, Minestom-B=[::1]:25566@26.4.1, broken-entry, =bad");

    assertFalse(routes.isEmpty());
    assertEquals(Optional.of(new ViaProxyRoute("10.42.1.15:25565", "26.4")),
        routes.get("MINESTOM-A"));
    assertEquals(Optional.of(new ViaProxyRoute("[::1]:25566", "26.4.1")),
        routes.get("minestom-b"));
    assertEquals(Optional.empty(), routes.get("lobby-1"));

    // Dynamic update and removal (e.g. SrinoProxy NATS KV instances watcher)
    ViaProxyRoute updated = new ViaProxyRoute("10.42.2.99:25565", "26.4");
    routes.put("pillars-1", updated);
    assertEquals(Optional.of(updated), routes.get("PILLARS-1"));

    routes.remove("pillars-1");
    assertEquals(Optional.empty(), routes.get("pillars-1"));

    assertThrows(IllegalArgumentException.class, () -> ViaProxyRoute.parseTarget("no-version"));
    assertThrows(IllegalArgumentException.class,
        () -> new ViaProxyRoute("host\u0007bad:25565", "26.4"));
  }

  @Test
  void seamlessPacketIdsSupportMc264And2641() {
    SeamlessPacketIds ids264 = SeamlessPacketIds.forVersion(ProtocolVersion.MINECRAFT_26_4);
    SeamlessPacketIds ids2641 = SeamlessPacketIds.forVersion(ProtocolVersion.MINECRAFT_26_4_1);
    assertNotNull(ids264);
    assertEquals(ids264, ids2641);
    assertEquals(0x27, ids264.forgetLevelChunk());
    assertEquals(0x2F, ids264.levelChunkWithLight());
    assertEquals(0x4F, ids264.removeEntities());
    assertEquals(0x87, ids264.updateAttributes());
    assertEquals(0x88, ids264.updateMobEffect());
    assertEquals(0x8E, ids264.trackedWaypoint());
  }
}
