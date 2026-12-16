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

import com.google.common.base.Preconditions;
import com.velocitypowered.api.proxy.server.ViaProxyRoute;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.checkerframework.checker.nullness.qual.Nullable;

/**
 * Srino: registry of backend servers routed through a shared ViaProxy instance using
 * {@code WildcardDomainHandling.INTERNAL}.
 *
 * <p>Routes can be pre-populated via {@code -Dvelocity.srino.viaProxyTargets} using comma-separated
 * {@code <serverName>=<targetHost>:<targetPort>@<protocolVersion>} entries, and updated dynamically
 * at runtime via {@link com.velocitypowered.api.proxy.ProxyServer#setViaProxyRoute}.</p>
 */
public final class ViaProxyRoutes {

  public static final String TARGETS_PROPERTY = "velocity.srino.viaProxyTargets";

  private static final Logger logger = LogManager.getLogger(ViaProxyRoutes.class);

  private final Map<String, ViaProxyRoute> routes = new ConcurrentHashMap<>();

  /**
   * Creates an empty route registry.
   */
  public ViaProxyRoutes() {
  }

  /**
   * Loads initial routes from the {@value #TARGETS_PROPERTY} system property.
   *
   * @return route registry populated from the system property
   */
  public static ViaProxyRoutes fromSystemProperty() {
    ViaProxyRoutes registry = parse(System.getProperty(TARGETS_PROPERTY));
    if (!registry.isEmpty()) {
      logger.info("Loaded {} ViaProxy INTERNAL route(s) from -D{}",
          registry.routes.size(), TARGETS_PROPERTY);
    }
    return registry;
  }

  /**
   * Parses a comma-separated {@code serverName=host:port@protocolVersion} list.
   * Malformed entries are logged and skipped.
   *
   * @param spec property value, or {@code null}/blank for an empty registry
   * @return parsed registry
   */
  public static ViaProxyRoutes parse(@Nullable String spec) {
    ViaProxyRoutes registry = new ViaProxyRoutes();
    if (spec == null || spec.isBlank()) {
      return registry;
    }
    for (String rawEntry : spec.split(",")) {
      String entry = rawEntry.trim();
      if (entry.isEmpty()) {
        continue;
      }
      int eq = entry.indexOf('=');
      if (eq <= 0 || eq == entry.length() - 1) {
        logger.warn("Ignoring malformed {} entry (expected name=host:port@version): {}",
            TARGETS_PROPERTY, entry);
        continue;
      }
      String serverName = entry.substring(0, eq).trim();
      String targetSpec = entry.substring(eq + 1).trim();
      try {
        registry.put(serverName, ViaProxyRoute.parseTarget(targetSpec));
      } catch (IllegalArgumentException e) {
        logger.warn("Ignoring invalid {} entry '{}': {}", TARGETS_PROPERTY, entry, e.getMessage());
      }
    }
    return registry;
  }

  /**
   * Associates a backend server name (case-insensitive) with a ViaProxy route.
   *
   * @param serverName registered server name
   * @param route      ViaProxy routing target
   */
  public void put(String serverName, ViaProxyRoute route) {
    Preconditions.checkNotNull(serverName, "serverName");
    Preconditions.checkNotNull(route, "route");
    String key = normalize(serverName);
    Preconditions.checkArgument(!key.isEmpty(), "serverName must not be blank");
    routes.put(key, route);
  }

  /**
   * Removes any ViaProxy route associated with the given server name.
   *
   * @param serverName registered server name
   */
  public void remove(String serverName) {
    Preconditions.checkNotNull(serverName, "serverName");
    routes.remove(normalize(serverName));
  }

  /**
   * Looks up the ViaProxy route for a backend server name (case-insensitive).
   *
   * @param serverName registered server name
   * @return configured route, or empty if the server connects directly
   */
  public Optional<ViaProxyRoute> get(String serverName) {
    Preconditions.checkNotNull(serverName, "serverName");
    return Optional.ofNullable(routes.get(normalize(serverName)));
  }

  /**
   * Returns whether no ViaProxy routes are configured.
   *
   * @return {@code true} if empty
   */
  public boolean isEmpty() {
    return routes.isEmpty();
  }

  private static String normalize(String serverName) {
    return serverName.trim().toLowerCase(Locale.US);
  }
}
