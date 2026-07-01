package com.mybatis.sql.plugin.core;

import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;

import java.io.File;
import java.nio.file.Path;

/**
 * 插件工具类 - Agent jar 定位等
 */
public class PluginUtil {

    private static final Logger LOG = Logger.getInstance(PluginUtil.class);
    private static final PluginId PLUGIN_ID = PluginId.getId("com.mybatis.sql.plugin");
    private static final String AGENT_JAR_NAME = "sql-agent";

    /** 缓存已找到的路径，避免重复查找 */
    private static volatile String cachedAgentJarPath;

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

        // 3. 从打开项目的 build 目录查找
        result = findInOpenProjects();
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
     */
    private static String findInPluginDir() {
        try {
            Path pluginPath = PluginManagerCore.getPlugin(PLUGIN_ID).getPluginPath();
            if (pluginPath != null) {
                File pluginDir = pluginPath.toFile();
                File[] dirs = pluginDir.listFiles();
                if (dirs != null) {
                    for (File dir : dirs) {
                        if ("lib".equals(dir.getName()) && dir.isDirectory()) {
                            File[] files = dir.listFiles();
                            if (files != null) {
                                for (File f : files) {
                                    if (isAgentJar(f)) {
                                        LOG.info("Found agent jar in plugin lib: " + f.getAbsolutePath());
                                        return f.getAbsolutePath();
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            LOG.debug("Failed to resolve agent from plugin dir: " + e.getMessage());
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
     * 从打开的项目中查找
     */
    private static String findInOpenProjects() {
        for (Project project : ProjectManager.getInstance().getOpenProjects()) {
            String basePath = project.getBasePath();
            if (basePath == null) continue;

            File libsDir = new File(basePath, "sql-agent/build/libs");
            LOG.info("Checking project dir for agent jar: " + libsDir.getAbsolutePath());
            String result = findAgentJarInDir(libsDir);
            if (result != null) {
                return result;
            }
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
