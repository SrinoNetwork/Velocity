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

package com.velocitypowered.proxy.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.server.ServerInfo;
import com.velocitypowered.api.proxy.server.ViaProxyRoute;
import com.velocitypowered.proxy.VelocityServer;
import com.velocitypowered.proxy.connection.MinecraftConnection;
import java.net.InetSocketAddress;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class PingSessionHandlerViaProxyTest {

  @Test
  void pingHandshakeUnmodifiedForDirectPaperServer() {
    VelocityServer server = mock(VelocityServer.class);
    when(server.getViaProxyRoute("lobby-1")).thenReturn(Optional.empty());
    VelocityRegisteredServer registered = new VelocityRegisteredServer(server,
        new ServerInfo("lobby-1", InetSocketAddress.createUnresolved("10.0.0.10", 25565)));

    PingSessionHandler withVhost = new PingSessionHandler(new CompletableFuture<>(),
        registered, mock(MinecraftConnection.class), ProtocolVersion.MINECRAFT_26_1, "play.srino.net");
    assertEquals("play.srino.net", withVhost.resolveHandshakeServerAddress());

    PingSessionHandler defaultHost = new PingSessionHandler(new CompletableFuture<>(),
        registered, mock(MinecraftConnection.class), ProtocolVersion.MINECRAFT_26_1, "");
    assertEquals("10.0.0.10", defaultHost.resolveHandshakeServerAddress());
  }

  @Test
  void pingHandshakeRewrittenForViaProxyRoutedServer() {
    VelocityServer server = mock(VelocityServer.class);
    ViaProxyRoute route = new ViaProxyRoute("10.42.1.15:25565", "26.4");
    when(server.getViaProxyRoute("minestom-a")).thenReturn(Optional.of(route));
    VelocityRegisteredServer registered = new VelocityRegisteredServer(server,
        new ServerInfo("minestom-a",
            InetSocketAddress.createUnresolved("viaproxy.modes.svc.cluster.local", 25565)));

    PingSessionHandler withVhost = new PingSessionHandler(new CompletableFuture<>(),
        registered, mock(MinecraftConnection.class), ProtocolVersion.MINECRAFT_26_4, "play.srino.net");
    assertEquals("play.srino.net\u000710.42.1.15:25565\u000726.4",
        withVhost.resolveHandshakeServerAddress());

    PingSessionHandler defaultHost = new PingSessionHandler(new CompletableFuture<>(),
        registered, mock(MinecraftConnection.class), ProtocolVersion.MINECRAFT_26_4, null);
    assertEquals("viaproxy.modes.svc.cluster.local\u000710.42.1.15:25565\u000726.4",
        defaultHost.resolveHandshakeServerAddress());
  }
}
