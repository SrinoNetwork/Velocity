/*
 * Copyright (C) 2026 Velocity Contributors
 *
 * The Velocity API is licensed under the terms of the MIT License. For more details,
 * reference the LICENSE file in the api top-level directory.
 */

package com.velocitypowered.api.proxy.server;

import com.google.common.base.Preconditions;
import com.google.common.net.HostAndPort;
import com.velocitypowered.api.network.ProtocolVersion;
import java.net.InetSocketAddress;
import org.checkerframework.checker.nullness.qual.Nullable;

/**
 * Target backend routing metadata for a server fronted by a shared ViaProxy instance configured
 * with {@code wildcard-domain-handling: INTERNAL}.
 *
 * <p>ViaProxy parses {@code <vhost>\u0007<targetHostPort>\u0007<targetProtocolVersion>} from the
 * Minecraft handshake address, restores {@code <vhost>}, and connects to {@code targetHostPort}
 * translating the client protocol to {@code targetProtocolVersion}.</p>
 *
 * @param targetHostPort        target backend host and port (e.g. {@code 10.42.1.15:25565})
 * @param targetProtocolVersion target Minecraft protocol name for ViaProxy (e.g. {@code 26.4})
 */
public record ViaProxyRoute(String targetHostPort, String targetProtocolVersion) {

  /** Field delimiter expected by ViaProxy {@code WildcardDomainHandling.INTERNAL}. */
  public static final char DELIMITER = '\u0007';

  /**
   * Maximum handshake hostname length accepted by Minecraft 1.7-26.3 clients and ViaProxy's
   * pre-26.4 handshake decoder. Keeping the formatted address within 255 characters guarantees
   * compatibility across all supported client versions.
   */
  public static final int MAX_HANDSHAKE_LENGTH = 255;

  /**
   * Validates the ViaProxy route fields.
   */
  public ViaProxyRoute {
    Preconditions.checkNotNull(targetHostPort, "targetHostPort");
    Preconditions.checkNotNull(targetProtocolVersion, "targetProtocolVersion");
    targetHostPort = targetHostPort.trim();
    targetProtocolVersion = targetProtocolVersion.trim();
    validateField("targetHostPort", targetHostPort);
    validateField("targetProtocolVersion", targetProtocolVersion);
    int suffixLength = 2 + targetHostPort.length() + targetProtocolVersion.length();
    Preconditions.checkArgument(suffixLength <= MAX_HANDSHAKE_LENGTH,
        "ViaProxy route suffix exceeds %s characters (%s)", MAX_HANDSHAKE_LENGTH, suffixLength);
  }

  /**
   * Parses a {@code <host>:<port>@<protocolVersion>} target specification.
   *
   * @param spec target specification
   * @return parsed route
   * @throws IllegalArgumentException if {@code spec} is blank or malformed
   */
  public static ViaProxyRoute parseTarget(String spec) {
    Preconditions.checkNotNull(spec, "spec");
    String trimmed = spec.trim();
    int at = trimmed.lastIndexOf('@');
    if (at <= 0 || at == trimmed.length() - 1) {
      throw new IllegalArgumentException(
          "Expected ViaProxy target '<host>:<port>@<protocolVersion>', got: " + spec);
    }
    return new ViaProxyRoute(trimmed.substring(0, at), trimmed.substring(at + 1));
  }

  /**
   * Formats the Minecraft handshake {@code serverAddress} field for ViaProxy {@code INTERNAL}
   * wildcard domain routing.
   *
   * <p>Any control or query delimiter ({@code \u0007}, {@code \0}, {@code ?}) in
   * {@code playerVhost} is truncated so untrusted client hostnames cannot inject or override the
   * ViaProxy routing target. If needed, {@code playerVhost} is trimmed so the resulting string
   * fits within {@link #MAX_HANDSHAKE_LENGTH}.</p>
   *
   * @param playerVhost the player's virtual host (or fallback server host)
   * @return formatted {@code <vhost>\u0007<targetHostPort>\u0007<targetProtocolVersion>} string
   */
  public String formatHandshakeAddress(@Nullable String playerVhost) {
    String sanitizedVhost = sanitizeVhost(playerVhost);
    String suffix = DELIMITER + targetHostPort + DELIMITER + targetProtocolVersion;
    int maxVhostLength = MAX_HANDSHAKE_LENGTH - suffix.length();
    if (sanitizedVhost.length() > maxVhostLength) {
      sanitizedVhost = sanitizedVhost.substring(0, maxVhostLength);
    }
    return sanitizedVhost + suffix;
  }

  /**
   * Returns {@code true} when {@code clientVersion} natively matches {@link #targetProtocolVersion},
   * meaning Velocity can connect directly to {@link #targetSocketAddress()} and bypass ViaProxy.
   *
   * @param clientVersion the connecting player's protocol version
   * @return {@code true} if no protocol translation is needed
   */
  public boolean matchesProtocol(@Nullable ProtocolVersion clientVersion) {
    if (clientVersion == null || clientVersion == ProtocolVersion.UNKNOWN) {
      return false;
    }
    for (String supported : clientVersion.getVersionsSupportedBy()) {
      if (supported.equalsIgnoreCase(targetProtocolVersion)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Parses {@link #targetHostPort} into an unresolved {@link InetSocketAddress} (defaulting to port
   * 25565) for direct backend connections when bypassing ViaProxy.
   *
   * @return unresolved backend socket address, or {@code null} if {@link #targetHostPort} cannot be
   *     parsed
   */
  public @Nullable InetSocketAddress targetSocketAddress() {
    try {
      HostAndPort parsed = HostAndPort.fromString(targetHostPort).withDefaultPort(25565);
      String host = parsed.getHost();
      if (host.isEmpty()) {
        return null;
      }
      return InetSocketAddress.createUnresolved(host, parsed.getPort());
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static String sanitizeVhost(@Nullable String vhost) {
    if (vhost == null || vhost.isEmpty()) {
      return "";
    }
    int cut = vhost.length();
    for (int i = 0; i < vhost.length(); i++) {
      char c = vhost.charAt(i);
      if (c == DELIMITER || c == '\0' || c == '?') {
        cut = i;
        break;
      }
    }
    return cut == vhost.length() ? vhost : vhost.substring(0, cut);
  }

  private static void validateField(String name, String value) {
    Preconditions.checkArgument(!value.isEmpty(), "%s must not be blank", name);
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c == DELIMITER || c == '\0' || c == '?' || Character.isWhitespace(c)) {
        throw new IllegalArgumentException(
            name + " contains disallowed character at index " + i + ": " + value);
      }
    }
  }
}
