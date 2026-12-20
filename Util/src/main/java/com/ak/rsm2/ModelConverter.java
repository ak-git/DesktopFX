package com.ak.rsm2;

@FunctionalInterface
public interface ModelConverter {
  Model toAbsolute(Model model);
}
