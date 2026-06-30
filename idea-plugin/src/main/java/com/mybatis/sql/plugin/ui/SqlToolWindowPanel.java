package com.mybatis.sql.plugin.ui;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.JBTable;
import com.mybatis.sql.plugin.core.AgentLoader;
import com.mybatis.sql.plugin.core.JvmProcessFinder;
import com.mybatis.sql.plugin.core.SqlReceiver;
import com.mybatis.sql.plugin.model.SqlEvent;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

/**
 * SQL 监控面板
 * 展示运行时捕获的 SQL 列表
 */
public class SqlToolWindowPanel extends JPanel {

    private final Project project;
    private final ToolWindow toolWindow;
    private final JBTable sqlTable;
    private final DefaultTableModel tableModel;
    private final JLabel statusLabel;
    private final JLabel versionLabel;
    private final JTextArea sqlDetailArea;

    private static SqlReceiver sqlReceiver;
    private static final int DEFAULT_PORT = 19527;
    private static final SimpleDateFormat TIME_FORMAT = new SimpleDateFormat("HH:mm:ss.SSS");

    public SqlToolWindowPanel(Project project, ToolWindow toolWindow) {
        this.project = project;
        this.toolWindow = toolWindow;

        setLayout(new BorderLayout());

        // === 顶部工具栏（按钮 + 状态） ===
        JPanel topPanel = new JPanel(new BorderLayout());
        topPanel.setBorder(new EmptyBorder(4, 8, 4, 8));

        // 左侧按钮区
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));

        JButton connectBtn = new JButton("连接进程");
        connectBtn.addActionListener(e -> doConnect());
        buttonPanel.add(connectBtn);

        JButton disconnectBtn = new JButton("断开连接");
        disconnectBtn.addActionListener(e -> doDisconnect());
        buttonPanel.add(disconnectBtn);

        JButton clearBtn = new JButton("清空 SQL");
        clearBtn.addActionListener(e -> doClear());
        buttonPanel.add(clearBtn);

        topPanel.add(buttonPanel, BorderLayout.WEST);

        // 右侧状态区
        JPanel statusPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        statusLabel = new JLabel("状态: 未连接");
        statusLabel.setForeground(Color.GRAY);
        statusPanel.add(statusLabel);
        statusPanel.add(Box.createHorizontalStrut(12));
        versionLabel = new JLabel("Agent: 未加载");
        versionLabel.setForeground(Color.GRAY);
        statusPanel.add(versionLabel);

        topPanel.add(statusPanel, BorderLayout.EAST);
        add(topPanel, BorderLayout.NORTH);

        // === 中间 SQL 列表 ===
        tableModel = new DefaultTableModel(
                new String[]{"时间", "PID", "进程", "Mapper", "方法", "完整 SQL"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        sqlTable = new JBTable(tableModel);
        sqlTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        sqlTable.getColumnModel().getColumn(0).setPreferredWidth(80);
        sqlTable.getColumnModel().getColumn(1).setPreferredWidth(60);
        sqlTable.getColumnModel().getColumn(2).setPreferredWidth(120);
        sqlTable.getColumnModel().getColumn(3).setPreferredWidth(120);
        sqlTable.getColumnModel().getColumn(4).setPreferredWidth(100);
        sqlTable.getColumnModel().getColumn(5).setPreferredWidth(400);

        // === 底部 SQL 详情区域 ===
        sqlDetailArea = new JTextArea();
        sqlDetailArea.setLineWrap(true);
        sqlDetailArea.setWrapStyleWord(true);
        sqlDetailArea.setEditable(false);
        sqlDetailArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

        // 点击行时显示 SQL 详情
        sqlTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int row = sqlTable.getSelectedRow();
                if (row >= 0) {
                    String sql = (String) tableModel.getValueAt(row, 5);
                    sqlDetailArea.setText(sql);
                }
            }
        });

        JBScrollPane tableScroll = new JBScrollPane(sqlTable);
        tableScroll.setPreferredSize(new Dimension(800, 200));

        JPanel detailPanel = new JPanel(new BorderLayout());
        detailPanel.setBorder(BorderFactory.createTitledBorder("SQL 详情 (点击复制)"));
        JBScrollPane detailScroll = new JBScrollPane(sqlDetailArea);
        detailPanel.add(detailScroll, BorderLayout.CENTER);

        // 右键复制 SQL
        sqlDetailArea.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e)) {
                    String text = sqlDetailArea.getText();
                    if (!text.isEmpty()) {
                        Toolkit.getDefaultToolkit()
                                .getSystemClipboard()
                                .setContents(new StringSelection(text), null);
                    }
                }
            }
        });

        // === 主布局 ===
        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tableScroll, detailPanel);
        splitPane.setDividerLocation(200);
        add(splitPane, BorderLayout.CENTER);
    }

    /**
     * 连接进程
     */
    private void doConnect() {
        // 查找 Java 进程
        List<JvmProcessFinder.JavaProcess> processes = JvmProcessFinder.findProcesses();
        if (processes.isEmpty()) {
            Messages.showInfoMessage(project, "未发现运行中的 Java 进程", "连接进程");
            return;
        }

        // 构建选择列表
        java.util.List<String> displayNames = processes.stream()
                .map(JvmProcessFinder.JavaProcess::toString)
                .collect(java.util.stream.Collectors.toList());
        
        // 使用输入对话框让用户选择进程
        String message = "选择要连接的 Java 进程：\n\n";
        for (int i = 0; i < displayNames.size(); i++) {
            message += (i + 1) + ". " + displayNames.get(i) + "\n";
        }
        message += "\n请输入序号 (1-" + displayNames.size() + "):";
        
        String input = Messages.showInputDialog(
                project,
                message,
                "连接 Java 进程",
                null
        );
        
        if (input == null || input.isEmpty()) return;
        
        int selected;
        try {
            selected = Integer.parseInt(input.trim()) - 1;
        } catch (NumberFormatException e) {
            return;
        }

        if (selected < 0 || selected >= processes.size()) return;

        JvmProcessFinder.JavaProcess selectedProcess = processes.get(selected);
        String pid = selectedProcess.getPid();

        // 启动 SQL 接收服务（如果未启动）
        if (sqlReceiver == null || !sqlReceiver.isRunning()) {
            sqlReceiver = new SqlReceiver(DEFAULT_PORT);
            sqlReceiver.start();
        }

        // Attach Agent
        boolean success = AgentLoader.attach(pid, DEFAULT_PORT);
        if (success) {
            updateStatus("已连接 [" + pid + "]", true);
            // 注册 SQL 事件监听
            sqlReceiver.addListener(this::addSqlEvent);
            Messages.showInfoMessage(project,
                    "成功连接到进程 [" + pid + "]\n开始捕获 MyBatis SQL...",
                    "连接成功");
        } else {
            String error = AgentLoader.getLastError();
            Messages.showErrorDialog(project,
                    "连接失败\n\n" +
                    "原因: " + (error != null ? error : "未知错误") + "\n\n" +
                    "请确保：\n" +
                    "1. 已执行 gradle :sql-agent:shadowJar 构建 Agent\n" +
                    "2. 目标进程是 Java 应用\n" +
                    "3. 当前用户有 Attach 权限",
                    "连接失败");
        }
    }

    /**
     * 断开连接
     */
    private void doDisconnect() {
        AgentLoader.detachAll();
        if (sqlReceiver != null) {
            sqlReceiver.stop();
        }
        updateStatus("未连接", false);
        Messages.showInfoMessage(project, "已断开所有连接", "断开连接");
    }

    /**
     * 清空 SQL 记录
     */
    private void doClear() {
        if (sqlReceiver != null) {
            sqlReceiver.clearEvents();
        }
        clearTable();
    }

    /**
     * 添加 SQL 事件到表格（在 EDT 线程中调用）
     */
    public void addSqlEvent(SqlEvent event) {
        ApplicationManager.getApplication().invokeLater(() -> {
            tableModel.addRow(new Object[]{
                    TIME_FORMAT.format(new Date(event.getTimestamp())),
                    event.getPid() != null ? event.getPid() : "",
                    shortenProcessName(event.getProcessName()),
                    event.getMapperClassName(),
                    event.getMethodName(),
                    event.getFullSql()
            });
            // 自动滚动到最新行
            int lastRow = tableModel.getRowCount() - 1;
            sqlTable.scrollRectToVisible(sqlTable.getCellRect(lastRow, 0, true));
        });
    }

    /**
     * 截断进程名称，只保留可执行文件名
     */
    private String shortenProcessName(String processName) {
        if (processName == null || processName.isEmpty()) return "";
        String exe = processName.split("\\s+")[0];
        int lastSep = Math.max(exe.lastIndexOf('/'), exe.lastIndexOf('\\'));
        return lastSep >= 0 ? exe.substring(lastSep + 1) : exe;
    }

    /**
     * 清空表格
     */
    public void clearTable() {
        ApplicationManager.getApplication().invokeLater(() -> {
            tableModel.setRowCount(0);
            sqlDetailArea.setText("");
        });
    }

    /**
     * 更新连接状态显示
     */
    public void updateStatus(String status, boolean connected) {
        ApplicationManager.getApplication().invokeLater(() -> {
            statusLabel.setText("状态: " + status);
            statusLabel.setForeground(connected ? new Color(0, 128, 0) : Color.GRAY);
        });
    }

    /**
     * 更新 Agent 版本显示
     */
    public void updateAgentVersion(String version) {
        ApplicationManager.getApplication().invokeLater(() -> {
            versionLabel.setText("Agent: " + version);
            versionLabel.setForeground(new Color(0, 100, 180));
        });
    }
}
