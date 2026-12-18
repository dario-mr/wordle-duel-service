package com.dariom.wds.config.nativeimage;

import static org.springframework.aot.hint.MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS;

import ch.qos.logback.classic.BasicConfigurator;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;

/**
 * Logback's fallback without a logback.xml, created by reflection before Spring configures logging.
 * The shared GraalVM metadata no longer lists it for logback 1.6, and the app then dies at startup.
 */
public class LogbackRuntimeHints implements RuntimeHintsRegistrar {

  @Override
  public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
    hints.reflection().registerType(BasicConfigurator.class, INVOKE_PUBLIC_CONSTRUCTORS);
  }

}
