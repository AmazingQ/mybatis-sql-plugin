package com.mybatis.sql.plugin.core;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.util.SystemInfo;

import java.io.File;
import java.net.URL;

/**
 * 插件工具类 - Agent jar 定位等
 */
public class PluginUtil {

    private static final Logger LOG = Logger.getInstance(PluginUtil.class);
    private static final String AGENT_JAR_NAME = "sql-agent";

    /** 缓存已找到的路径，避免重复查找 */
    private static volatile String cachedAgentJarPath;
    /** 缓存插件安装路径（用于诊断） */
    private static volatile String cachedPluginInstallPath;

    /**
     * 获取插件安装目录（用于诊断信息）
     */
    public static String getPluginInstallPath() {
        if (cachedPluginInstallPath != null) {
            return cachedPluginInstallPath;
        }
        
        // 策略 1：通过 getCodeSource 获取
        try {
            java.security.ProtectionDomain pd = PluginUtil.class.getProtectionDomain();
            if (pd != null && pd.getCodeSource() != null) {
                URL classUrl = pd.getCodeSource().getLocation();
                if (classUrl != null) {
                    File classLocation = new File(classUrl.toURI());
                    cachedPluginInstallPath = classLocation.getAbsolutePath();
                    return cachedPluginInstallPath;
                }
            }
        } catch (Exception e) {
            LOG.debug("Failed to get plugin path via getCodeSource: " + e.getMessage());
        }
        
        // 策略 2：通过 getResource 获取类文件位置
        try {
            URL resourceUrl = PluginUtil.class.getResource("/META-INF/plugin.xml");
            if (resourceUrl != null) {
                String urlStr = resourceUrl.toString();
                // 格式可能是 jar:file:/path/to/plugin.jar!/META-INF/plugin.xml
                if (urlStr.startsWith("jar:file:")) {
                    String jarPath = urlStr.substring(9, urlStr.indexOf("!"));
                    // URL 解码，将 %20 转换为空格
                    cachedPluginInstallPath = java.net.URLDecoder.decode(jarPath, "UTF-8");
                    return cachedPluginInstallPath;
                } else if (urlStr.startsWith("file:")) {
                    String filePath = urlStr.substring(5);
                    int idx = filePath.indexOf("/META-INF/plugin.xml");
                    if (idx > 0) {
                        // URL 解码，将 %20 转换为空格
                        cachedPluginInstallPath = java.net.URLDecoder.decode(filePath.substring(0, idx), "UTF-8");
                        return cachedPluginInstallPath;
                    }
                }
            }
        } catch (Exception e) {
            LOG.debug("Failed to get plugin path via getResource: " + e.getMessage());
        }
        
        // 策略 3：返回类加载器信息作为诊断
        try {
            ClassLoader cl = PluginUtil.class.getClassLoader();
            if (cl != null) {
                cachedPluginInstallPath = "ClassLoader: " + cl.getClass().getName() + " @ " + cl.toString();
                return cachedPluginInstallPath;
            }
        } catch (Exception e) {
            LOG.debug("Failed to get plugin path via classloader: " + e.getMessage());
        }
        
        return "unknown (getCodeSource and getResource both returned null)";
    }

    /**
     * 获取 Agent Core jar 路径
     * <p>
     * 查找顺序：
     * 1. 缓存路径（如果之前已找到过）
     * 2. 插件安装目录的 lib/ 下（生产模式）
     * 3. 工作目录的 build 目录（runIde 开发模式）
     * 4. 打开项目的 build 目录
     * 5. 用户目录下的缓存
     */
    public static String getAgentCoreJarPath() {
        // 0. 缓存命中
        if (cachedAgentJarPath != null && new File(cachedAgentJarPath).exists()) {
            return cachedAgentJarPath;
        }

        String result = null;

        // 1. 从插件安装目录查找（生产模式）
        result = findInPluginDir();
        if (result != null) {
            cachedAgentJarPath = result;
            return result;
        }

        // 2. 从工作目录查找（runIde 模式下 user.dir 就是插件项目根目录）
        result = findInWorkingDir();
        if (result != null) {
            cachedAgentJarPath = result;
            return result;
        }

        // 4. 从用户目录查找
        String userHome = System.getProperty("user.home");
        File userJar = new File(userHome, ".mybatis-sql-plugin/sql-agent.jar");
        if (userJar.exists()) {
            result = userJar.getAbsolutePath();
            LOG.info("Found agent jar (user dir): " + result);
            cachedAgentJarPath = result;
            return result;
        }

        LOG.warn("sql-agent.jar not found in any location! " +
                "workingDir=" + System.getProperty("user.dir") + ", " +
                "userHome=" + userHome);
        return null;
    }

    /**
     * 从插件安装目录查找（生产模式）
     * 通过当前类的代码源位置推断插件目录，然后查找 agent jar
     */
    private static String findInPluginDir() {
        File classLocation = null;
        
        // 策略 1：通过 getCodeSource 获取类位置
        try {
            java.security.ProtectionDomain pd = PluginUtil.class.getProtectionDomain();
            if (pd != null && pd.getCodeSource() != null) {
                URL classUrl = pd.getCodeSource().getLocation();
                if (classUrl != null) {
                    classLocation = new File(classUrl.toURI());
                    LOG.info("Plugin class location (getCodeSource): " + classLocation.getAbsolutePath());
                }
            }
        } catch (Exception e) {
            LOG.debug("Failed to get class location via getCodeSource: " + e.getMessage());
        }
        
        // 策略 2：通过 getResource 获取类位置
        if (classLocation == null) {
            try {
                URL resourceUrl = PluginUtil.class.getResource("/META-INF/plugin.xml");
                if (resourceUrl != null) {
                    String urlStr = resourceUrl.toString();
                    LOG.info("Plugin resource URL (getResource): " + urlStr);
                    if (urlStr.startsWith("jar:file:")) {
                        String jarPath = urlStr.substring(9, urlStr.indexOf("!"));
                        // URL 解码，将 %20 转换为空格
                        jarPath = java.net.URLDecoder.decode(jarPath, "UTF-8");
                        classLocation = new File(jarPath);
                    } else if (urlStr.startsWith("file:")) {
                        String filePath = urlStr.substring(5);
                        int idx = filePath.indexOf("/META-INF/plugin.xml");
                        if (idx > 0) {
                            // URL 解码，将 %20 转换为空格
                            filePath = java.net.URLDecoder.decode(filePath.substring(0, idx), "UTF-8");
                            classLocation = new File(filePath);
                        }
                    }
                }
            } catch (Exception e) {
                LOG.debug("Failed to get class location via getResource: " + e.getMessage());
            }
        }
        
        if (classLocation == null) {
            LOG.warn("Could not determine plugin class location");
            return null;
        }
        
        try {
            LOG.info("Plugin class location: " + classLocation.getAbsolutePath());

            // 情况 1：类在 JAR 文件中（plugins/xxx/lib/idea-plugin-x.x.x.jar）
            // agent jar 在同一 lib/ 目录下
            if (classLocation.isFile() && classLocation.getName().endsWith(".jar")) {
                File libDir = classLocation.getParentFile();
                String result = findAgentJarInLibDir(libDir);
                if (result != null) return result;
            }

            // 情况 2：类在解压目录中（plugins/xxx/classes/）
            // agent jar 在 plugins/xxx/lib/ 目录下
            if (classLocation.isDirectory()) {
                // 向上查找，直到找到包含 lib/ 子目录的插件根目录
                File dir = classLocation;
                while (dir != null) {
                    File libDir = new File(dir, "lib");
                    if (libDir.isDirectory()) {
                        String result = findAgentJarInLibDir(libDir);
                        if (result != null) return result;
                    }
                    dir = dir.getParentFile();
                }
            }

            // 情况 3：兜底 - 从 classLocation 向上递归搜索 agent jar（最多 3 层）
            File dir = classLocation.isFile() ? classLocation.getParentFile() : classLocation;
            for (int i = 0; i < 3 && dir != null; i++) {
                String result = findAgentJarRecursive(dir, 2);
                if (result != null) return result;
                dir = dir.getParentFile();
            }

        } catch (Exception e) {
            LOG.warn("Failed to resolve agent from plugin dir: " + e.getMessage());
        }
        return null;
    }

    /**
     * 在 lib 目录中查找 agent jar
     */
    private static String findAgentJarInLibDir(File libDir) {
        if (libDir == null || !libDir.isDirectory()) return null;
        File[] files = libDir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            if (isAgentJar(f)) {
                LOG.info("Found agent jar in plugin lib: " + f.getAbsolutePath());
                return f.getAbsolutePath();
            }
        }
        return null;
    }

    /**
     * 递归搜索 agent jar（限制深度）
     */
    private static String findAgentJarRecursive(File dir, int maxDepth) {
        if (dir == null || !dir.isDirectory() || maxDepth < 0) return null;
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            if (isAgentJar(f)) {
                LOG.info("Found agent jar (recursive): " + f.getAbsolutePath());
                return f.getAbsolutePath();
            }
        }
        for (File f : files) {
            if (f.isDirectory()) {
                String result = findAgentJarRecursive(f, maxDepth - 1);
                if (result != null) return result;
            }
        }
        return null;
    }

    /**
     * 从工作目录查找（runIde 模式下 user.dir 可能是 idea-plugin 子目录或项目根目录）
     */
    private static String findInWorkingDir() {
        String workDir = System.getProperty("user.dir");
        if (workDir == null) return null;

        // 直接查找 user.dir/sql-agent/build/libs
        File libsDir = new File(workDir, "sql-agent/build/libs");
        LOG.info("Checking working dir for agent jar: " + libsDir.getAbsolutePath());
        String result = findAgentJarInDir(libsDir);
        if (result != null) return result;

        // runIde 的 user.dir 可能是 idea-plugin 子目录，尝试查找父目录
        File parentDir = new File(workDir).getParentFile();
        if (parentDir != null) {
            File parentLibsDir = new File(parentDir, "sql-agent/build/libs");
            LOG.info("Checking parent dir for agent jar: " + parentLibsDir.getAbsolutePath());
            result = findAgentJarInDir(parentLibsDir);
            if (result != null) return result;
        }

        return null;
    }



    /**
     * 在指定目录中查找 agent jar
     */
    private static String findAgentJarInDir(File dir) {
        if (!dir.isDirectory()) return null;

        File[] jars = dir.listFiles();
        if (jars == null) return null;

        for (File jar : jars) {
            if (isAgentJar(jar)) {
                LOG.info("Found agent jar: " + jar.getAbsolutePath());
                return jar.getAbsolutePath();
            }
        }
        return null;
    }

    /**
     * 判断是否是 agent jar 文件
     */
    private static boolean isAgentJar(File file) {
        String name = file.getName();
        return name.startsWith(AGENT_JAR_NAME)
                && name.endsWith(".jar")
                && !name.contains("sources")
                && !name.contains("javadoc");
    }
}
