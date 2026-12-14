package com.intellij.util.xmlb;

import java.lang.annotation.Annotation;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Type;

public interface Accessor {
    Object read(Object bean);
    Object readUnsafe(Object bean) throws IllegalAccessException, InvocationTargetException;
    int readInt(Object bean) throws IllegalAccessException, InvocationTargetException;
    long readLong(Object bean) throws IllegalAccessException, InvocationTargetException;
    float readFloat(Object bean) throws IllegalAccessException, InvocationTargetException;
    double readDouble(Object bean) throws IllegalAccessException, InvocationTargetException;
    boolean readBoolean(Object bean) throws IllegalAccessException, InvocationTargetException;
    <T extends Annotation> T getAnnotation(Class<T> type);
    <T extends Annotation> boolean isAnnotationPresent(Class<T> type);
    String getName();
    Class<?> getValueClass();
    Type getGenericType();
    boolean isWritable();
}
