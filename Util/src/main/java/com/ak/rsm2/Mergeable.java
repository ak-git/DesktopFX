package com.ak.rsm2;

@FunctionalInterface
public interface Mergeable<T> {
  T merge(T that);
}
