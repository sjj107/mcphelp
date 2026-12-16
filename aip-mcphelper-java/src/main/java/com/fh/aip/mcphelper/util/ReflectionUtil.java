package com.fh.aip.mcphelper.util;

import com.fh.aip.mcphelper.annotation.Param;
import org.reflections.Reflections;
import org.reflections.scanners.Scanners;
import org.reflections.util.ClasspathHelper;
import org.reflections.util.ConfigurationBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public class ReflectionUtil {
    private static final Logger logger = LoggerFactory.getLogger(ReflectionUtil.class);

    public static <T extends Annotation> T getMethodAnnotation(Method method, Class<T> annotationClass) {
        return method.getAnnotation(annotationClass);
    }

    public static <T extends Annotation> T getParameterAnnotation(Parameter parameter, Class<T> annotationClass) {
        return parameter.getAnnotation(annotationClass);
    }

    public static String getParameterName(Parameter parameter, String defaultName) {
        Param paramAnnotation = getParameterAnnotation(parameter, Param.class);
        return parameter.getName();
    }

    public static boolean isPrimitiveOrWrapper(Class<?> clazz) {
        return clazz.isPrimitive() ||
                clazz == String.class ||
                clazz == Integer.class || clazz == int.class ||
                clazz == Long.class || clazz == long.class ||
                clazz == Double.class || clazz == double.class ||
                clazz == Float.class || clazz == float.class ||
                clazz == Boolean.class || clazz == boolean.class ||
                clazz == Byte.class || clazz == byte.class ||
                clazz == Short.class || clazz == short.class ||
                clazz == Character.class || clazz == char.class;
    }

    /**
     * 扫描所有带指定注解的类（不指定包名，全类路径扫描）
     */
    public static Set<Class<?>> scanAnnotatedClasses(Class<? extends Annotation> annotationClass) {
        Set<Class<?>> result = new HashSet<>();

        try {
            // 方法1: 使用Reflections库扫描整个类路径
            result.addAll(scanWithReflections(annotationClass));
        } catch (Exception e) {
            logger.warn("Reflections scanning failed, fallback to manual scanning", e);
        }

        try {
            // 方法2: 手动扫描类路径
            result.addAll(scanManually(annotationClass));
        } catch (Exception e) {
            logger.error("Manual scanning failed", e);
        }

        return result;
    }

    /**
     * 使用Reflections库扫描
     */
    private static Set<Class<?>> scanWithReflections(Class<? extends Annotation> annotationClass) {
        return scanWithReflections(null, annotationClass);
    }

    /**
     * 扫描指定包下所有带指定注解的类
     */
    public static Set<Class<?>> scanWithReflections(String packageName, Class<? extends Annotation> annotationClass) {
        Set<Class<?>> result = new HashSet<>();

        try {
            // 获取所有类路径URL
            Set<URL> urls = new HashSet<>(ClasspathHelper.forJavaClassPath());
            urls.addAll(ClasspathHelper.forClassLoader());

            // 创建Reflections配置
            ConfigurationBuilder config = new ConfigurationBuilder()
                    .setUrls(urls)
                    .setScanners(Scanners.TypesAnnotated);
            if (packageName != null && !packageName.isEmpty()) {
                config.forPackages(packageName);
            }

            Reflections reflections = new Reflections(config);
            result.addAll(reflections.getTypesAnnotatedWith(annotationClass));

        } catch (Exception e) {
            logger.warn("Reflections scanning failed", e);
        }

        return result;
    }

    /**
     * 手动扫描类路径
     */
    private static Set<Class<?>> scanManually(Class<? extends Annotation> annotationClass) {
        Set<Class<?>> result = new HashSet<>();

        try {
            // 获取类路径
            String classpath = System.getProperty("java.class.path");
            String[] classpathEntries = classpath.split(File.pathSeparator);

            for (String entry : classpathEntries) {
                File file = new File(entry);
                if (file.exists()) {
                    if (file.isDirectory()) {
                        scanDirectory(file, "", result, annotationClass);
                    } else if (file.getName().endsWith(".jar")) {
                        scanJarFile(file, result, annotationClass);
                    }
                }
            }
        } catch (Exception e) {
            logger.error("Manual scanning error", e);
        }

        return result;
    }

    /**
     * 扫描目录中的类文件
     */
    private static void scanDirectory(File directory, String packageName,
                                      Set<Class<?>> result, Class<? extends Annotation> annotationClass) {
        File[] files = directory.listFiles();
        if (files == null) return;

        for (File file : files) {
            if (file.isDirectory()) {
                // 递归扫描子目录
                String newPackageName = packageName.isEmpty() ?
                        file.getName() : packageName + "." + file.getName();
                scanDirectory(file, newPackageName, result, annotationClass);
            } else if (file.getName().endsWith(".class")) {
                // 加载并检查类
                String className = packageName.isEmpty() ?
                        file.getName().substring(0, file.getName().length() - 6) :
                        packageName + "." + file.getName().substring(0, file.getName().length() - 6);

                try {
                    Class<?> clazz = Class.forName(className);
                    if (clazz.isAnnotationPresent(annotationClass)) {
                        result.add(clazz);
                    }
                } catch (ClassNotFoundException | NoClassDefFoundError e) {
                    // 忽略无法加载的类
                    logger.debug("Could not load class: " + className, e);
                } catch (Exception e) {
                    logger.debug("Error checking class: " + className, e);
                }
            }
        }
    }

    /**
     * 扫描JAR文件中的类
     */
    private static void scanJarFile(File jarFile, Set<Class<?>> result,
                                    Class<? extends Annotation> annotationClass) {
        try (JarFile jar = new JarFile(jarFile)) {
            Enumeration<JarEntry> entries = jar.entries();

            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String entryName = entry.getName();

                if (entryName.endsWith(".class")) {
                    // 转换为类名
                    String className = entryName.substring(0, entryName.length() - 6)
                            .replace('/', '.')
                            .replace('\\', '.');

                    try {
                        Class<?> clazz = Class.forName(className);
                        if (clazz.isAnnotationPresent(annotationClass)) {
                            result.add(clazz);
                        }
                    } catch (ClassNotFoundException | NoClassDefFoundError e) {
                        // 忽略无法加载的类
                        logger.debug("Could not load class from jar: " + className, e);
                    } catch (Exception e) {
                        logger.debug("Error checking class from jar: " + className, e);
                    }
                }
            }
        } catch (IOException e) {
            logger.warn("Could not scan jar file: " + jarFile.getAbsolutePath(), e);
        }
    }

    /**
     * 获取当前应用的所有类路径URL
     */
    public static Set<URL> getAllClasspathUrls() {
        Set<URL> urls = new HashSet<>();

        try {
            // 从系统属性获取
            String classpath = System.getProperty("java.class.path");
            if (classpath != null) {
                String[] entries = classpath.split(File.pathSeparator);
                for (String entry : entries) {
                    File file = new File(entry);
                    if (file.exists()) {
                        urls.add(file.toURI().toURL());
                    }
                }
            }

            // 从类加载器获取
            ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
            if (classLoader instanceof URLClassLoader) {
                urls.addAll(Arrays.asList(((URLClassLoader) classLoader).getURLs()));
            }

            // 从系统类加载器获取
            urls.addAll(ClasspathHelper.forJavaClassPath());
            urls.addAll(ClasspathHelper.forClassLoader());

        } catch (Exception e) {
            logger.warn("Error getting classpath URLs", e);
        }

        return urls;
    }
}
