package com.mybatis.sql.plugin.ui;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.JBTable;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.*;
import java.util.List;

/**
 * Java 端口占用查看对话框
 * 查看所有 Java 进程的端口占用情况，支持按端口/进程名搜索和停止进程
 */
public class PortInspectorDialog extends JDialog {

    private final DefaultTableModel tableModel;
    private final JBTable portTable;
    private final JTextField searchField;
    private final JButton killBtn;
    private final JLabel hintLabel;

    private List<PortEntry> allEntries = new ArrayList<>();

    public PortInspectorDialog(Window parent) {
        super(parent, "Java 端口占用", ModalityType.MODELESS);
        setSize(750, 480);
        setMinimumSize(new Dimension(600, 350));
        setLocationRelativeTo(parent);
        setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

        JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(new EmptyBorder(10, 10, 10, 10));

        // === 顶部：搜索栏 ===
        JPanel topPanel = new JPanel(new BorderLayout(8, 0));
        topPanel.add(new JLabel("搜索:"), BorderLayout.WEST);
        searchField = new JTextField();
        searchField.setToolTipText("输入端口号、进程名或 PID 进行筛选");
        searchField.addActionListener(e -> applyFilter());
        topPanel.add(searchField, BorderLayout.CENTER);
        JButton refreshBtn = new JButton("刷新");
        refreshBtn.addActionListener(e -> loadPorts());
        topPanel.add(refreshBtn, BorderLayout.EAST);
        content.add(topPanel, BorderLayout.NORTH);

        // === 中间：表格 ===
        tableModel = new DefaultTableModel(
                new String[]{"PID", "进程名", "端口", "协议", "监听地址"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        portTable = new JBTable(tableModel);
        portTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        portTable.getColumnModel().getColumn(0).setPreferredWidth(60);
        portTable.getColumnModel().getColumn(1).setPreferredWidth(250);
        portTable.getColumnModel().getColumn(2).setPreferredWidth(80);
        portTable.getColumnModel().getColumn(3).setPreferredWidth(60);
        portTable.getColumnModel().getColumn(4).setPreferredWidth(180);

        JBScrollPane scrollPane = new JBScrollPane(portTable);
        content.add(scrollPane, BorderLayout.CENTER);

        // === 底部 ===
        JPanel bottomPanel = new JPanel(new BorderLayout());
        hintLabel = new JLabel(" ");
        hintLabel.setForeground(JBColor.GRAY);
        bottomPanel.add(hintLabel, BorderLayout.WEST);

        JPanel actionPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        killBtn = new JButton("停止进程");
        killBtn.setForeground(JBColor.RED);
        killBtn.setToolTipText("强制停止选中的 Java 进程");
        killBtn.addActionListener(e -> killSelectedProcess());
        actionPanel.add(killBtn);

        JButton closeBtn = new JButton("关闭");
        closeBtn.addActionListener(e -> dispose());
        actionPanel.add(closeBtn);
        bottomPanel.add(actionPanel, BorderLayout.EAST);

        content.add(bottomPanel, BorderLayout.SOUTH);

        setContentPane(content);

        // ESC 关闭
        KeyStroke esc = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0, false);
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(esc, "ESCAPE");
        getRootPane().getActionMap().put("ESCAPE", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dispose();
            }
        });

        // 异步加载
        loadPorts();
    }

    // ==================== 数据加载 ====================

    private void loadPorts() {
        hintLabel.setText("正在扫描...");
        killBtn.setEnabled(false);
        tableModel.setRowCount(0);

        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            List<PortEntry> entries = scanJavaPorts();
            entries.sort(Comparator.comparingInt(e -> {
                try {
                    return Integer.parseInt(e.port);
                } catch (NumberFormatException ex) {
                    return Integer.MAX_VALUE;
                }
            }));
            SwingUtilities.invokeLater(() -> {
                allEntries = entries;
                applyFilter();
            });
        });
    }

    private void applyFilter() {
        String keyword = searchField.getText().trim().toLowerCase();
        tableModel.setRowCount(0);

        for (PortEntry entry : allEntries) {
            if (keyword.isEmpty()
                    || entry.port.contains(keyword)
                    || entry.processName.toLowerCase().contains(keyword)
                    || entry.pid.contains(keyword)) {
                tableModel.addRow(new Object[]{
                        entry.pid,
                        entry.processName,
                        entry.port,
                        entry.protocol,
                        entry.address
                });
            }
        }

        int count = tableModel.getRowCount();
        String text = "共 " + count + " 条记录";
        if (!keyword.isEmpty() && allEntries.size() > count) {
            text += "（已筛选，总计 " + allEntries.size() + "）";
        }
        hintLabel.setText(text);
        killBtn.setEnabled(count > 0);
    }

    // ==================== 停止进程 ====================

    private void killSelectedProcess() {
        int row = portTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "请先选择要停止的进程",
                    "提示", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        String pid = (String) tableModel.getValueAt(row, 0);
        String name = (String) tableModel.getValueAt(row, 1);
        String port = (String) tableModel.getValueAt(row, 2);

        int confirm = JOptionPane.showConfirmDialog(this,
                "确定要停止以下进程吗？\n\nPID: " + pid + "\n进程: " + name + "\n端口: " + port + "\n\n此操作不可撤销！",
                "确认停止进程", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);

        if (confirm != JOptionPane.YES_OPTION) return;

        hintLabel.setText("正在停止进程 " + pid + "...");
        killBtn.setEnabled(false);

        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            boolean success = killProcess(pid);
            SwingUtilities.invokeLater(() -> {
                if (success) {
                    JOptionPane.showMessageDialog(this,
                            "进程 " + pid + " 已停止", "成功", JOptionPane.INFORMATION_MESSAGE);
                    loadPorts();
                } else {
                    JOptionPane.showMessageDialog(this,
                            "停止进程失败，可能需要管理员权限\n（可尝试在终端手动执行 kill -9 " + pid + "）",
                            "失败", JOptionPane.ERROR_MESSAGE);
                    killBtn.setEnabled(true);
                }
            });
        });
    }

    private boolean killProcess(String pid) {
        try {
            boolean isWindows = System.getProperty("os.name").toLowerCase().contains("win");
            if (isWindows) {
                Process p = new ProcessBuilder("taskkill", "/PID", pid, "/F")
                        .redirectErrorStream(true).start();
                return p.waitFor() == 0;
            } else {
                // 先尝试 SIGTERM
                Process p = new ProcessBuilder("kill", pid).redirectErrorStream(true).start();
                int exitCode = p.waitFor();
                if (exitCode == 0) {
                    Thread.sleep(500);
                    return true;
                }
                // SIGTERM 失败，尝试 SIGKILL
                Process p2 = new ProcessBuilder("kill", "-9", pid).redirectErrorStream(true).start();
                return p2.waitFor() == 0;
            }
        } catch (Exception e) {
            return false;
        }
    }

    // ==================== 端口扫描 ====================

    private List<PortEntry> scanJavaPorts() {
        List<PortEntry> entries = new ArrayList<>();
        try {
            // 1. 获取 Java 进程 PID -> 名称映射
            Map<String, String> javaPids = getJavaProcessMap();
            if (javaPids.isEmpty()) {
                SwingUtilities.invokeLater(() -> hintLabel.setText("未发现 Java 进程"));
                return entries;
            }

            // 2. 获取端口占用
            boolean isWindows = System.getProperty("os.name").toLowerCase().contains("win");
            if (isWindows) {
                entries = scanWindowsPorts(javaPids);
            } else {
                entries = scanUnixPorts(javaPids);
            }
        } catch (Exception e) {
            SwingUtilities.invokeLater(() -> hintLabel.setText("扫描失败: " + e.getMessage()));
        }
        return entries;
    }

    /**
     * 获取 Java 进程 PID -> 名称映射
     * 优先使用 jps -l，失败时回退到 Attach API
     */
    private Map<String, String> getJavaProcessMap() {
        Map<String, String> map = new LinkedHashMap<>();
        try {
            Process p = new ProcessBuilder("jps", "-l").redirectErrorStream(true).start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                String[] parts = line.split("\\s+", 2);
                String pid = parts[0];
                String name = parts.length > 1 ? parts[1] : "Java";
                if (isIdeProcess(name)) continue;
                if (name.length() > 80) name = name.substring(0, 77) + "...";
                map.put(pid, name);
            }
            reader.close();
            p.waitFor();
        } catch (Exception e) {
            // jps 不可用，使用 Attach API
            try {
                for (com.sun.tools.attach.VirtualMachineDescriptor vm :
                        com.sun.tools.attach.VirtualMachine.list()) {
                    String name = vm.displayName();
                    if (name == null || name.isEmpty()) name = "Java";
                    if (isIdeProcess(name)) continue;
                    if (name.length() > 80) name = name.substring(0, 77) + "...";
                    map.put(vm.id(), name);
                }
            } catch (Exception ignored) {
            }
        }
        return map;
    }

    /**
     * 判断是否为 IDE 相关进程（IntelliJ IDEA、Gradle、Maven 等）
     */
    private boolean isIdeProcess(String name) {
        if (name == null) return true;
        String lower = name.toLowerCase();
        return lower.contains("intellij")
                || lower.contains("idea")
                || lower.contains("gradle")
                || lower.contains("maven")
                || lower.contains("kotlin")
                || lower.contains("launcher")
                || lower.contains("fsnotifier")
                || lower.contains("sun.tools.jps");
    }

    /**
     * macOS/Linux: 使用 lsof 扫描 TCP LISTEN 端口
     */
    private List<PortEntry> scanUnixPorts(Map<String, String> javaPids) {
        List<PortEntry> entries = new ArrayList<>();
        try {
            Process p = new ProcessBuilder("/bin/sh", "-c", "lsof -i -P -n -sTCP:LISTEN")
                    .redirectErrorStream(true).start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            reader.readLine(); // skip header
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split("\\s+");
                if (parts.length < 9) continue;

                String pid = parts[1];
                if (!javaPids.containsKey(pid)) continue;

                // 查找 TCP/UDP 关键字，其后跟地址
                String protocol = "";
                String address = "";
                for (int i = 0; i < parts.length; i++) {
                    if (parts[i].equals("TCP") || parts[i].equals("UDP")) {
                        protocol = parts[i];
                        if (i + 1 < parts.length) {
                            address = parts[i + 1];
                        }
                        break;
                    }
                }
                if (address.isEmpty()) continue;

                int colonIdx = address.lastIndexOf(':');
                String port = colonIdx >= 0 ? address.substring(colonIdx + 1) : address;

                PortEntry entry = new PortEntry();
                entry.pid = pid;
                entry.processName = javaPids.get(pid);
                entry.port = port;
                entry.protocol = protocol;
                entry.address = address;
                entries.add(entry);
            }
            reader.close();
            p.waitFor();
        } catch (Exception e) {
            // lsof 不可用，尝试 netstat
            entries = scanUnixPortsWithNetstat(javaPids);
        }
        return entries;
    }

    /**
     * Linux 回退：使用 netstat -tlnp
     */
    private List<PortEntry> scanUnixPortsWithNetstat(Map<String, String> javaPids) {
        List<PortEntry> entries = new ArrayList<>();
        try {
            Process p = new ProcessBuilder("/bin/sh", "-c", "netstat -tlnp 2>/dev/null")
                    .redirectErrorStream(true).start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            // tcp  0  0  0.0.0.0:8080  0.0.0.0:*  LISTEN  12345/java
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (!line.startsWith("tcp") && !line.startsWith("udp")) continue;
                String[] parts = line.split("\\s+");
                if (parts.length < 7) continue;

                String protocol = parts[0].toUpperCase();
                String localAddr = parts[3]; // 0.0.0.0:8080
                int colonIdx = localAddr.lastIndexOf(':');
                if (colonIdx < 0) continue;
                String port = localAddr.substring(colonIdx + 1);

                // PID/进程名在最后一列: 12345/java
                String pidProc = parts[parts.length - 1];
                int slashIdx = pidProc.indexOf('/');
                String pid = slashIdx >= 0 ? pidProc.substring(0, slashIdx) : pidProc;

                if (!javaPids.containsKey(pid)) continue;

                PortEntry entry = new PortEntry();
                entry.pid = pid;
                entry.processName = javaPids.get(pid);
                entry.port = port;
                entry.protocol = protocol;
                entry.address = localAddr;
                entries.add(entry);
            }
            reader.close();
            p.waitFor();
        } catch (Exception ignored) {
        }
        return entries;
    }

    /**
     * Windows: 使用 netstat -ano
     */
    private List<PortEntry> scanWindowsPorts(Map<String, String> javaPids) {
        List<PortEntry> entries = new ArrayList<>();
        try {
            Process p = new ProcessBuilder("cmd", "/c", "netstat -ano").redirectErrorStream(true).start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            //   TCP    0.0.0.0:8080    0.0.0.0:0    LISTENING    12345
            //   TCP    [::]:8080       [::]:0       LISTENING    12345
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (!line.startsWith("TCP") && !line.startsWith("UDP")) continue;
                String[] parts = line.split("\\s+");
                if (parts.length < 5) continue;

                String protocol = parts[0];
                String localAddr = parts[1]; // 0.0.0.0:8080 or [::]:8080
                String pid = parts[parts.length - 1];

                if (!javaPids.containsKey(pid)) continue;

                int colonIdx = localAddr.lastIndexOf(':');
                if (colonIdx < 0) continue;
                String port = localAddr.substring(colonIdx + 1);

                PortEntry entry = new PortEntry();
                entry.pid = pid;
                entry.processName = javaPids.get(pid);
                entry.port = port;
                entry.protocol = protocol;
                entry.address = localAddr;
                entries.add(entry);
            }
            reader.close();
            p.waitFor();
        } catch (Exception ignored) {
        }
        return entries;
    }

    // ==================== 数据结构 ====================

    static class PortEntry {
        String pid;
        String processName;
        String port;
        String protocol;
        String address;
    }
}
