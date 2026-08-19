package com.mybatis.sql.plugin.ui;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.JBTable;
import com.mybatis.sql.plugin.core.PluginUtil;
import com.mybatis.sql.plugin.core.SqlPluginConfig;
import com.mybatis.sql.plugin.core.SqlReceiverHolder;
import com.mybatis.sql.plugin.model.SqlEvent;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.function.Consumer;

/**
 * SQL 监控面板
 * 自动接收并展示运行时捕获的 SQL 列表。
 * Agent 通过 JavaProgramPatcher 在程序启动时自动注入，无需手动连接。
 */
public class SqlToolWindowPanel extends JPanel {

    private final Project project;
    private final ToolWindow toolWindow;
    private final JBTable sqlTable;
    private final DefaultTableModel tableModel;
    private final JLabel statusLabel;
    private final JLabel versionLabel;
    private final JTextArea sqlDetailArea;

    /** 全局事件监听器引用（用于 dispose 时移除） */
    private Consumer<SqlEvent> eventListener;

    /** 端口占用对话框引用（用于点击切换开关） */
    private PortInspectorDialog portInspectorDialog;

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

        JButton portBtn = new JButton("设置端口");
        portBtn.addActionListener(e -> doChangePort());
        buttonPanel.add(portBtn);

        JButton portInspectorBtn = new JButton("端口占用");
        portInspectorBtn.setToolTipText("查看所有 Java 进程的端口占用情况，支持停止进程");
        portInspectorBtn.addActionListener(e -> showPortInspector());
        buttonPanel.add(portInspectorBtn);

        JButton clearBtn = new JButton("清空 SQL");
        clearBtn.addActionListener(e -> doClear());
        buttonPanel.add(clearBtn);

        topPanel.add(buttonPanel, BorderLayout.WEST);

        // 右侧状态区
        JPanel statusPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        statusLabel = new JLabel("状态: 等待中...");
        statusLabel.setForeground(Color.GRAY);
        statusPanel.add(statusLabel);
        statusPanel.add(Box.createHorizontalStrut(12));
        versionLabel = new JLabel("Agent: 等待连接");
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
        detailPanel.setBorder(BorderFactory.createTitledBorder("SQL 详情 (右键复制)"));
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

        // === 自动注册 SQL 事件监听 ===
        registerEventListener();
        // 刷新状态显示
        refreshStatus();
    }

    /**
     * 注册全局 SQL 事件监听
     */
    private void registerEventListener() {
        eventListener = event -> {
            addSqlEvent(event);
            // 动态更新 Agent 版本
            if (event.getAgentVersion() != null) {
                updateAgentVersion(event.getAgentVersion());
            }
        };
        SqlReceiverHolder.addListener(eventListener);
    }

    /**
     * 刷新状态显示
     */
    private void refreshStatus() {
        if (SqlReceiverHolder.isRunning()) {
            updateStatus("监听中 (端口 " + SqlReceiverHolder.getReceiver().getPort() + ")", true);
        } else {
            updateStatus("未启动", false);
        }
        // 检查 agent jar 状态
        String agentJar = PluginUtil.getAgentCoreJarPath();
        if (agentJar != null) {
            // 截取文件名显示
            String shortPath = agentJar;
            if (shortPath.length() > 50) {
                shortPath = "..." + shortPath.substring(shortPath.length() - 47);
            }
            versionLabel.setText("Agent: 就绪");
            versionLabel.setForeground(new JBColor(new Color(0, 128, 0), new Color(0, 128, 0)));
            versionLabel.setToolTipText(agentJar);
        } else {
            String pluginPath = com.mybatis.sql.plugin.core.PluginUtil.getPluginInstallPath();
            versionLabel.setText("Agent: 未找到 jar");
            versionLabel.setForeground(JBColor.RED);
            versionLabel.setToolTipText("未找到 sql-agent.jar\n插件路径: " + pluginPath);
        }
    }

    /**
     * 显示/关闭端口占用对话框（点击切换开关）
     */
    private void showPortInspector() {
        // 已打开则关闭，避免重复新建窗口
        if (portInspectorDialog != null && portInspectorDialog.isShowing()) {
            portInspectorDialog.dispose();
            portInspectorDialog = null;
            return;
        }

        Window parent = SwingUtilities.getWindowAncestor(this);
        portInspectorDialog = new PortInspectorDialog(parent);
        // 窗口通过任意方式关闭（关闭按钮/ESC）后清理引用
        portInspectorDialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                portInspectorDialog = null;
            }
        });
        portInspectorDialog.setVisible(true);
    }

    /**
     * 修改端口
     */
    private void doChangePort() {
        int currentPort = SqlPluginConfig.getInstance().getPort();
        String input = javax.swing.JOptionPane.showInputDialog(
                this,
                "请输入监听端口号：",
                "设置端口",
                javax.swing.JOptionPane.QUESTION_MESSAGE
        );
        if (input == null || input.isEmpty()) return;

        int newPort;
        try {
            newPort = Integer.parseInt(input.trim());
            if (newPort < 1 || newPort > 65535) {
                javax.swing.JOptionPane.showMessageDialog(this,
                        "端口号必须在 1 ~ 65535 之间", "无效端口", javax.swing.JOptionPane.WARNING_MESSAGE);
                return;
            }
        } catch (NumberFormatException ex) {
            return;
        }

        if (newPort == currentPort) return;

        SqlPluginConfig.getInstance().setPort(newPort);
        // 重启 SqlReceiver 以使用新端口
        SqlReceiverHolder.stop();
        SqlReceiverHolder.ensureReceiverRunning();
        refreshStatus();
        javax.swing.JOptionPane.showMessageDialog(this,
                "端口已更改为 " + newPort + "，接收服务已重启",
                "端口设置", javax.swing.JOptionPane.INFORMATION_MESSAGE);
    }

    /**
     * 清空 SQL 记录
     */
    private void doClear() {
        SqlReceiverHolder.clearEvents();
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
            if (lastRow >= 0) {
                sqlTable.scrollRectToVisible(sqlTable.getCellRect(lastRow, 0, true));
            }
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
            versionLabel.setText("Agent: v" + version);
            versionLabel.setForeground(new Color(0, 100, 180));
        });
    }

    /**
     * 清理资源（面板销毁时调用）
     */
    public void dispose() {
        if (eventListener != null) {
            SqlReceiverHolder.removeListener(eventListener);
            eventListener = null;
        }
    }
}
