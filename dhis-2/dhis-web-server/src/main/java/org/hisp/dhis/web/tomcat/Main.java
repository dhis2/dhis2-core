/*
 * Copyright (c) 2004-2022, University of Oslo
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 * list of conditions and the following disclaimer.
 *
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation
 * and/or other materials provided with the distribution.
 *
 * 3. Neither the name of the copyright holder nor the names of its contributors 
 * may be used to endorse or promote products derived from this software without
 * specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR
 * ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
 * (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
 * LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON
 * ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package org.hisp.dhis.web.tomcat;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.catalina.Container;
import org.apache.catalina.Context;
import org.apache.catalina.Executor;
import org.apache.catalina.Host;
import org.apache.catalina.Lifecycle;
import org.apache.catalina.LifecycleEvent;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.LifecycleListener;
import org.apache.catalina.LifecycleState;
import org.apache.catalina.WebResource;
import org.apache.catalina.WebResourceRoot;
import org.apache.catalina.WebResourceRoot.ResourceSetType;
import org.apache.catalina.WebResourceSet;
import org.apache.catalina.Wrapper;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.loader.WebappLoader;
import org.apache.catalina.startup.Tomcat;
import org.apache.catalina.startup.Tomcat.FixContextListener;
import org.apache.catalina.util.LifecycleBase;
import org.apache.catalina.valves.ErrorReportValve;
import org.apache.catalina.valves.RemoteIpValve;
import org.apache.catalina.webresources.AbstractResourceSet;
import org.apache.catalina.webresources.EmptyResource;
import org.apache.catalina.webresources.StandardRoot;
import org.apache.logging.log4j.LogManager;
import org.apache.tomcat.util.http.Rfc6265CookieProcessor;
import org.apache.tomcat.util.scan.StandardJarScanFilter;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.util.ObjectUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.FileSystemUtils;
import org.springframework.util.ReflectionUtils;
import org.springframework.util.StringUtils;

/**
 * This code is a modified version of the original code from Spring Boot project. It serves as the
 * main entry point for the embedded server. It starts an embedded Tomcat server
 *
 * @author Phillip Webb
 * @author Andy Wilkinson
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
public class Main {

  static {
    // Keep logging alive until Tomcat has closed the Spring context.
    System.setProperty("log4j.shutdownHookEnabled", "false");
  }

  private static final Logger log = LoggerFactory.getLogger(Main.class);

  private static final Integer DEFAULT_HTTP_PORT = 8080;

  /** The connection timeout of the server.xml of the standalone Tomcat images. */
  static final int CONNECTION_TIMEOUT_MILLIS = 20000;

  /** Environment variables that only catalina.sh of a standalone Tomcat reads. */
  private static final List<String> TOMCAT_SCRIPT_VARIABLES = List.of("CATALINA_OPTS", "JAVA_OPTS");

  private static int getPort() {
    return Integer.parseInt(
        ObjectUtils.firstNonNull(
            System.getProperty("server.port"),
            System.getenv("SERVER_PORT"),
            Integer.toString(DEFAULT_HTTP_PORT)));
  }

  private static String getContextPath() {
    return contextPath(
        System.getProperty("server.servlet.context.path"),
        System.getenv("SERVER_SERVLET_CONTEXT_PATH"),
        System.getProperty("context.path"));
  }

  /**
   * Resolves the context path. {@code context.path} is the system property the server.xml of the
   * standalone Tomcat images reads, so settings made for those images keep working.
   */
  static String contextPath(String property, String environment, String tomcatProperty) {
    String path = ObjectUtils.firstNonNull(property, environment, tomcatProperty, "");
    // Tomcat names the root context "", not "/".
    return "/".equals(path) ? "" : path;
  }

  /** Connector settings of the server.xml of the standalone Tomcat images. */
  static void configureConnector(Connector connector) {
    connector.setProperty("relaxedQueryChars", "\\ { } | [ ]");
    connector.setProperty("connectionTimeout", Integer.toString(CONNECTION_TIMEOUT_MILLIS));
  }

  /**
   * Applies the cookie settings the server.xml of the standalone Tomcat images reads from the
   * {@code context.cookiePath} and {@code context.sameSiteCookies} system properties. Without a
   * cookie path the session cookie uses the context path. {@code context.sameSiteCookies} is the
   * SameSite attribute of cookies that do not set one; the session cookie sets it from {@code
   * session.cookie.samesite} in dhis.conf.
   */
  static void configureSessionCookie(Context context, String cookiePath, String sameSiteCookies) {
    if (StringUtils.hasText(cookiePath)) {
      context.setSessionCookiePath(cookiePath);
    }
    if (StringUtils.hasText(sameSiteCookies)) {
      Rfc6265CookieProcessor cookieProcessor = new Rfc6265CookieProcessor();
      try {
        cookieProcessor.setSameSiteCookies(sameSiteCookies);
      } catch (IllegalStateException ex) {
        throw new IllegalArgumentException(
            "Unsupported context.sameSiteCookies '"
                + sameSiteCookies
                + "'. Supported values: unset, none, lax, strict",
            ex);
      }
      context.setCookieProcessor(cookieProcessor);
    }
  }

  static boolean useAccessLog(String property, String environment) {
    return Boolean.parseBoolean(ObjectUtils.firstNonNull(property, environment, "false"));
  }

  /** Writes the access log to standard output when enabled. It is off by default. */
  static void configureAccessLog(Host host, boolean enabled) {
    if (enabled) {
      host.getPipeline().addValve(new StdoutAccessLogValve());
      log.info("Access log is written to standard output (server.tomcat.accesslog.enabled=true)");
    }
  }

  /** Returns the set environment variables that only catalina.sh of a standalone Tomcat reads. */
  static List<String> ignoredTomcatScriptVariables(Map<String, String> environment) {
    return TOMCAT_SCRIPT_VARIABLES.stream()
        .filter(name -> StringUtils.hasText(environment.get(name)))
        .toList();
  }

  static boolean useForwardHeaders(String property, String environment) {
    String strategy = ObjectUtils.firstNonNull(property, environment, "none");
    return switch (strategy.toLowerCase(Locale.ROOT)) {
      case "none" -> false;
      case "native" -> true;
      default ->
          throw new IllegalArgumentException(
              "Unsupported server.forward-headers-strategy '"
                  + strategy
                  + "'. Supported values: none, native");
    };
  }

  static void configureForwardHeaders(Tomcat tomcat, boolean enabled, String internalProxies) {
    if (!enabled) {
      log.info("Forwarded headers are not honoured (server.forward-headers-strategy=none)");
      return;
    }
    RemoteIpValve valve = new RemoteIpValve();
    valve.setRemoteIpHeader("X-Forwarded-For");
    valve.setProtocolHeader("X-Forwarded-Proto");
    valve.setProtocolHeaderHttpsValue("https");
    valve.setPortHeader("X-Forwarded-Port");
    valve.setHostHeader("X-Forwarded-Host");
    if (internalProxies != null) {
      valve.setInternalProxies(internalProxies);
    }
    var pipeline = tomcat.getEngine().getPipeline();
    pipeline.addValve(valve);
    // The application must read the client address the valve resolved, never the client-supplied
    // entries the valve leaves in the header.
    pipeline.addValve(new RemoteIpHeaderRemovalValve(valve.getRemoteIpHeader()));
    String trusted = valve.getInternalProxies();
    log.info(
        "Forwarded headers are honoured; trusted internal proxies: {}",
        trusted == null ? "none" : trusted);
  }

  static Tomcat createTomcat(
      String baseDir, int port, boolean forwardHeaders, String internalProxies) {
    Tomcat tomcat = new Tomcat();
    // Tomcat fixes its base directory the first time the server is created, so the base dir and
    // port must be set before anything (such as the forwarded headers valve) calls getServer().
    tomcat.setBaseDir(baseDir);
    tomcat.setPort(port);
    configureForwardHeaders(tomcat, forwardHeaders, internalProxies);
    configureErrorReport(tomcat.getHost());
    return tomcat;
  }

  /**
   * Hides the exception and the Tomcat version on Tomcat error pages, like the server.xml of
   * dhis2-server-tools. The host adds its default error report valve only when the pipeline has
   * none, so this valve replaces it. The exception is still logged.
   */
  static void configureErrorReport(Host host) {
    ErrorReportValve valve = new ErrorReportValve();
    valve.setShowReport(false);
    valve.setShowServerInfo(false);
    host.getPipeline().addValve(valve);
  }

  public static void main(String[] args) throws Exception {
    List<String> ignoredVariables = ignoredTomcatScriptVariables(System.getenv());
    if (!ignoredVariables.isEmpty()) {
      String names = String.join(", ", ignoredVariables);
      log.warn(
          "Ignoring {}: embedded Tomcat does not read them. Set JVM options with JAVA_TOOL_OPTIONS"
              + " and the context path with SERVER_SERVLET_CONTEXT_PATH.",
          names);
    }

    String baseDir = createTempDir();
    int port = getPort();
    Tomcat tomcat =
        createTomcat(
            baseDir,
            port,
            useForwardHeaders(
                System.getProperty("server.forward-headers-strategy"),
                System.getenv("SERVER_FORWARD_HEADERS_STRATEGY")),
            ObjectUtils.firstNonNull(
                System.getProperty("server.tomcat.remoteip.internal-proxies"),
                System.getenv("SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES")));

    Connector connector = new Connector("org.apache.coyote.http11.Http11NioProtocol");
    connector.setThrowOnFailure(true);
    tomcat.getService().addConnector(connector);
    connector.setPort(port);
    configureConnector(connector);
    tomcat.setConnector(connector);
    registerConnectorExecutor(tomcat, connector);

    Host host = tomcat.getHost();
    host.setAutoDeploy(false);
    configureAccessLog(
        host,
        useAccessLog(
            System.getProperty("server.tomcat.accesslog.enabled"),
            System.getenv("SERVER_TOMCAT_ACCESSLOG_ENABLED")));

    TomcatEmbeddedContext context = new TomcatEmbeddedContext();
    TomcatStarter starter = new TomcatStarter();
    context.setStarter(starter);
    context.addServletContainerInitializer(starter, Collections.emptySet());
    context.setName("/");
    context.setDisplayName("/");
    context.setPath(getContextPath());
    configureSessionCookie(
        context,
        System.getProperty("context.cookiePath"),
        System.getProperty("context.sameSiteCookies"));
    context.setMimeMappings(MimeMappings.lazyCopy(MimeMappings.DEFAULT));

    context.setResources(new LoaderHidingResourceRoot(context));
    context.addLifecycleListener(new FixContextListener());
    ClassLoader parentClassLoader = Main.class.getClassLoader();
    context.setParentClassLoader(parentClassLoader);
    configureTldPatterns(context);
    WebappLoader loader = new WebappLoader();
    loader.setLoaderInstance(new TomcatEmbeddedWebappClassLoader(parentClassLoader));
    loader.setDelegate(true);
    context.setLoader(loader);

    addDefaultServlet(context);

    context.addLifecycleListener(new StaticResourceConfigurer(context));

    Thread.currentThread().setContextClassLoader(context.getParentClassLoader());

    host.addChild(context);

    // Registered once the server exists, so the hook never creates it concurrently.
    Runtime.getRuntime()
        .addShutdownHook(new Thread(() -> shutdown(tomcat, baseDir), "tomcat-shutdown"));

    try {
      tomcat.start();
    } catch (Exception ex) {
      log.error("FATAL: Failed to start embedded Tomcat. Shutting down.", ex);
      System.exit(1);
    }

    // Spring context failures during ContextLoaderListener are caught internally by
    // Tomcat — the context transitions to FAILED then STOPPED, but tomcat.start()
    // returns normally. starter.getStartUpException() is also null because the
    // exception occurs after TomcatStarter.onStartup() has already completed
    // (onStartup only registers the listener; Spring context init runs later).
    // Check the context lifecycle state explicitly.
    if (context.getState() != LifecycleState.STARTED) {
      log.error(
          "FATAL: Web application context failed to start (state: {}). Shutting down.",
          context.getStateName());
      System.exit(1);
    }

    Exception startUpException = starter.getStartUpException();
    if (startUpException != null) {
      log.error("FATAL: Failed to initialize Spring context. Shutting down.", startUpException);
      System.exit(1);
    }

    Thread awaitThread =
        new Thread("container-" + (1)) {
          @Override
          public void run() {
            try {
              performDeferredLoadOnStartup(tomcat);
            } catch (Exception ex) {
              log.error("FATAL: Failed during deferred servlet startup. Shutting down.", ex);
              System.exit(1);
            }
            tomcat.getServer().await();
          }
        };
    awaitThread.setContextClassLoader(Main.class.getClassLoader());
    awaitThread.setDaemon(false);
    awaitThread.start();
  }

  private static void configureTldPatterns(TomcatEmbeddedContext context) {
    StandardJarScanFilter filter = new StandardJarScanFilter();
    filter.setTldSkip(
        StringUtils.collectionToCommaDelimitedString(
            new LinkedHashSet<>(TldPatterns.DEFAULT_SKIP)));
    filter.setTldScan(
        StringUtils.collectionToCommaDelimitedString(
            new LinkedHashSet<>(TldPatterns.DEFAULT_SCAN)));
    context.getJarScanner().setJarScanFilter(filter);
  }

  private static void performDeferredLoadOnStartup(Tomcat tomcat) {
    try {
      for (Container child : tomcat.getHost().findChildren()) {
        if (child instanceof TomcatEmbeddedContext embeddedContext) {
          embeddedContext.deferredLoadOnStartup();
        }
      }
    } catch (Exception ex) {
      if (ex instanceof WebServerException webServerException) {
        throw webServerException;
      }
      throw new WebServerException("Unable to start embedded Tomcat connectors", ex);
    }
  }

  private static void registerConnectorExecutor(Tomcat tomcat, Connector connector) {
    if (connector.getProtocolHandler().getExecutor() instanceof Executor executor) {
      tomcat.getService().addExecutor(executor);
    }
  }

  private static void addDefaultServlet(Context context) {
    Wrapper defaultServlet = context.createWrapper();
    defaultServlet.setName("default");
    defaultServlet.setServletClass("org.apache.catalina.servlets.DefaultServlet");
    defaultServlet.addInitParameter("debug", "0");
    defaultServlet.addInitParameter("listings", "false");
    defaultServlet.setLoadOnStartup(1);
    // Otherwise the default location of a Spring DispatcherServlet cannot be set
    defaultServlet.setOverridable(true);
    context.addChild(defaultServlet);
    context.addServletMappingDecoded("/", "default");
  }

  /**
   * Stops and destroys Tomcat, which closes the Spring context. Skips both while Tomcat is still
   * starting: Spring starts inside the synchronized {@link LifecycleBase#start()}, so calling the
   * synchronized {@code stop()} would block the shutdown hook until startup completes. The JVM then
   * exits without waiting for startup. {@code getState()} does not take the lock.
   */
  static void stopTomcat(Tomcat tomcat) {
    LifecycleState state = tomcat.getServer().getState();
    if (state != LifecycleState.STARTED && state != LifecycleState.FAILED) {
      log.info("Embedded Tomcat is in state {}, exiting without graceful shutdown", state);
      return;
    }
    try {
      tomcat.stop();
    } catch (Exception ex) {
      log.error("Failed to stop embedded Tomcat", ex);
    }
    try {
      tomcat.destroy();
    } catch (Exception ex) {
      log.error("Failed to destroy embedded Tomcat", ex);
    }
  }

  private static void shutdown(Tomcat tomcat, String baseDir) {
    stopTomcat(tomcat);
    try {
      FileSystemUtils.deleteRecursively(Path.of(baseDir));
      log.info("Deleted embedded Tomcat base directory: {}", baseDir);
    } catch (Exception ex) {
      log.error("Failed to delete embedded Tomcat base directory: {}", baseDir, ex);
    }
    try {
      LogManager.shutdown();
    } catch (Exception ex) {
      log.error("Failed to shut down logging", ex);
    }
  }

  private static String createTempDir() {
    try {
      File tempDir = File.createTempFile("tomcat.", "." + CodeGenerator.generateCode(8));
      tempDir.delete();
      tempDir.mkdir();
      return tempDir.getAbsolutePath();
    } catch (IOException ex) {
      throw new RuntimeException(
          "Unable to create tempDir. java.io.tmpdir is set to "
              + System.getProperty("java.io.tmpdir"),
          ex);
    }
  }

  private static final class LoaderHidingResourceRoot extends StandardRoot {
    private LoaderHidingResourceRoot(TomcatEmbeddedContext context) {
      super(context);
    }

    @Override
    protected WebResourceSet createMainResourceSet() {
      return new LoaderHidingWebResourceSet(super.createMainResourceSet());
    }
  }

  private static final class LoaderHidingWebResourceSet extends AbstractResourceSet {

    private final WebResourceSet delegate;

    private final Method initInternal;

    private LoaderHidingWebResourceSet(WebResourceSet delegate) {
      this.delegate = delegate;
      try {
        this.initInternal = LifecycleBase.class.getDeclaredMethod("initInternal");
        this.initInternal.setAccessible(true);
      } catch (Exception ex) {
        throw new IllegalStateException(ex);
      }
    }

    @Override
    public WebResource getResource(String path) {
      if (path.startsWith("/org/springframework/boot")) {
        return new EmptyResource(getRoot(), path);
      }
      return this.delegate.getResource(path);
    }

    @Override
    public String[] list(String path) {
      return this.delegate.list(path);
    }

    @Override
    public Set<String> listWebAppPaths(String path) {
      return this.delegate.listWebAppPaths(path).stream()
          .filter(webAppPath -> !webAppPath.startsWith("/org/springframework/boot"))
          .collect(Collectors.toSet());
    }

    @Override
    public boolean mkdir(String path) {
      return this.delegate.mkdir(path);
    }

    @Override
    public boolean write(String path, InputStream is, boolean overwrite) {
      return this.delegate.write(path, is, overwrite);
    }

    @Override
    public URL getBaseUrl() {
      return this.delegate.getBaseUrl();
    }

    @Override
    public void setReadOnly(boolean readOnly) {
      this.delegate.setReadOnly(readOnly);
    }

    @Override
    public boolean isReadOnly() {
      return this.delegate.isReadOnly();
    }

    @Override
    public void gc() {
      this.delegate.gc();
    }

    @Override
    public void setAllowLinking(boolean b) {
      // no
    }

    @Override
    public boolean getAllowLinking() {
      return false;
    }

    @Override
    protected void initInternal() throws LifecycleException {
      if (this.delegate instanceof LifecycleBase) {
        try {
          ReflectionUtils.invokeMethod(this.initInternal, this.delegate);
        } catch (Exception ex) {
          throw new LifecycleException(ex);
        }
      }
    }
  }

  protected static final List<URL> getUrlsOfJarsWithMetaInfResources() {
    return staticResourceJars.getUrls();
  }

  private static final StaticResourceJars staticResourceJars = new StaticResourceJars();

  private static final class StaticResourceConfigurer implements LifecycleListener {

    private static final String WEB_APP_MOUNT = "/";

    private static final String INTERNAL_PATH = "/META-INF/resources";

    private final Context context;

    private StaticResourceConfigurer(Context context) {
      this.context = context;
    }

    @Override
    public void lifecycleEvent(LifecycleEvent event) {
      if (event.getType().equals(Lifecycle.CONFIGURE_START_EVENT)) {
        addResourceJars(getUrlsOfJarsWithMetaInfResources());
      }
    }

    private void addResourceJars(List<URL> resourceJarUrls) {
      for (URL url : resourceJarUrls) {
        String path = url.getPath();
        if (path.endsWith(".jar") || path.endsWith(".jar!/")) {
          String jar = url.toString();
          if (!jar.startsWith("jar:")) {
            // A jar file in the file system. Convert to Jar URL.
            jar = "jar:" + jar + "!/";
          }
          addResourceSet(jar);
        } else {
          addResourceSet(url.toString());
        }
      }
    }

    private void addResourceSet(String resource) {
      try {
        if (isInsideClassicNestedJar(resource)) {
          addClassicNestedResourceSet(resource);
          return;
        }
        WebResourceRoot root = this.context.getResources();
        URL url = new URL(resource);
        if (isInsideNestedJar(resource)) {
          root.addJarResources(new NestedJarResourceSet(url, root, WEB_APP_MOUNT, INTERNAL_PATH));
        } else {
          root.createWebResourceSet(
              ResourceSetType.RESOURCE_JAR, WEB_APP_MOUNT, url, INTERNAL_PATH);
        }
      } catch (Exception ex) {
        // Ignore (probably not a directory)
      }
    }

    private void addClassicNestedResourceSet(String resource) throws MalformedURLException {
      // It's a nested jar but we now don't want the suffix because Tomcat
      // is going to try and locate it as a root URL (not the resource
      // inside it)
      URL url = new URL(resource.substring(0, resource.length() - 2));
      this.context
          .getResources()
          .createWebResourceSet(ResourceSetType.RESOURCE_JAR, WEB_APP_MOUNT, url, INTERNAL_PATH);
    }

    private boolean isInsideClassicNestedJar(String resource) {
      return !isInsideNestedJar(resource) && resource.indexOf("!/") < resource.lastIndexOf("!/");
    }

    private boolean isInsideNestedJar(String resource) {
      return resource.startsWith("jar:nested:");
    }
  }
}
