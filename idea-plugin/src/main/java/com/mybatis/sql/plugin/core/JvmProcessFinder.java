package com.mybatis.sql.plugin.core;

import com.sun.tools.attach.VirtualMachineDescriptor;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 本地 Java 进程发现器
 * 使用 Attach API 列出当前机器上所有 Java 进程
 */
public class JvmProcessFinder {

    /**
     * 获取所有 Java 进程列表
     */
    public static List<JavaProcess> findProcesses() {
        List<VirtualMachineDescriptor> vms = com.sun.tools.attach.VirtualMachine.list();
        List<JavaProcess> result = new ArrayList<>();

        for (VirtualMachineDescriptor vm : vms) {
            String displayName = vm.displayName();
            // 过滤掉 IDE 自身进程和 Agent 进程
            if (displayName.contains("idea") || displayName.contains("gradle")
                    || displayName.contains("launcher") || displayName.isEmpty()) {
                continue;
            }
            result.add(new JavaProcess(vm.id(), displayName));
        }

        return result;
    }

    /**
     * Java 进程信息
     */
    public static class JavaProcess {
        private final String pid;
        private final String displayName;

        public JavaProcess(String pid, String displayName) {
            this.pid = pid;
            this.displayName = displayName;
        }

        public String getPid() {
            return pid;
        }

        public String getDisplayName() {
            return displayName;
        }

        @Override
        public String toString() {
            // 截断过长的显示名
            String shortName = displayName.length() > 60
                    ? displayName.substring(0, 57) + "..."
                    : displayName;
            return "[" + pid + "] " + shortName;
        }
    }
}
