/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/MainApp.java
Amac: UniZip masaustu runtime bootstrap
Modul - Java
Version: 0.3.1
Aciklama: Windows identity ve paid authority runtime kompozisyonundan aktarilir
Bagimli Oldugu Katman: Controller | Service | View
*/
package com.unizip.desktop;

import com.unizip.desktop.controllers.ArchiveController;
import com.unizip.desktop.controllers.StartupController;
import com.unizip.desktop.repositories.HistoryRepository;
import com.unizip.desktop.repositories.RecentArchiveRepository;
import com.unizip.desktop.repositories.SettingsRepository;
import com.unizip.desktop.repositories.UpdateConfigRepository;
import com.unizip.desktop.repositories.UpdateRepository;
import com.unizip.desktop.repositories.LicenseRepository;
import com.unizip.desktop.services.ArchiveService;
import com.unizip.desktop.services.DesktopRuntimeServices;
import com.unizip.desktop.services.FeatureGateService;
import com.unizip.desktop.services.FileAssociationService;
import com.unizip.desktop.services.ExplorerShellCommandService;
import com.unizip.desktop.services.LanguageService;
import com.unizip.desktop.services.LogService;
import com.unizip.desktop.services.LicenseGuardService;
import com.unizip.desktop.services.LicenseService;
import com.unizip.desktop.services.RecentArchiveService;
import com.unizip.desktop.services.SettingsService;
import com.unizip.desktop.services.ThemeService;
import com.unizip.desktop.services.UpdateService;
import com.unizip.desktop.tools.ChecksumTool;
import com.unizip.desktop.tools.ExternalEditorTool;
import com.unizip.desktop.tools.FileSystemTool;
import com.unizip.desktop.tools.DeviceFingerprintTool;
import com.unizip.desktop.tools.LicenseApiTool;
import com.unizip.desktop.tools.FlatLafTool;
import com.unizip.desktop.tools.JavaZipTool;
import com.unizip.desktop.tools.SafeExtractTool;
import com.unizip.desktop.tools.SimpleYamlTool;
import com.unizip.desktop.tools.UserDirectoryTool;
import com.unizip.desktop.tools.UserDataDirectoryTool;
import com.unizip.desktop.tools.UpdateApiTool;
import com.unizip.desktop.tools.VersionTool;
import com.unizip.desktop.tools.WindowsRegistryTool;
import com.unizip.desktop.views.MainFrame;

import com.unizip.desktop.models.ArchiveOperationResult;

import javax.swing.JOptionPane;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingWorker;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.nio.file.Path;

public final class MainApp {
    private MainApp() {
    }

    public static void main(String[] args) {
        launch(
                args,
                DesktopRuntimeServices.community());
    }

    public static void launch(
            String[] args,
            DesktopRuntimeServices runtimeServices) {
        DesktopRuntimeServices safeRuntimeServices =
                java.util.Objects.requireNonNull(
                        runtimeServices,
                        "runtimeServices");
        String[] safeArgs =
                args == null
                        ? new String[0]
                        : args.clone();

        SwingUtilities.invokeLater(
                () -> start(
                        safeArgs,
                        safeRuntimeServices));
    }

    private static void start(
            String[] args,
            DesktopRuntimeServices runtimeServices) {
        SimpleYamlTool yamlTool = new SimpleYamlTool();
        Path userDataDirectory;
        try {
            userDataDirectory = UserDataDirectoryTool.fromSystem();
        } catch (IllegalArgumentException exception) {
            String message = "Kullanıcı veri dizini ayarı geçersiz. Mutlak bir dizin yolu belirtin.";
            if (args.length > 0 && "--batch".equalsIgnoreCase(args[0])) {
                System.err.println(message);
                System.exit(3);
            } else {
                JOptionPane.showMessageDialog(null, message, "UniZip", JOptionPane.ERROR_MESSAGE);
            }
            return;
        }
        SettingsRepository settingsRepository = new SettingsRepository(userDataDirectory);
        ThemeService themeService = new ThemeService(yamlTool, settingsRepository);
        FlatLafTool flatLafTool = new FlatLafTool();
        flatLafTool.install(themeService.activeThemeMode());
        LanguageService languageService = new LanguageService(yamlTool, settingsRepository);
        FileAssociationService fileAssociationService = new FileAssociationService(
                new WindowsRegistryTool(), runtimeServices.windowsAssociationIdentity());
        SettingsService settingsService = new SettingsService(settingsRepository, themeService, languageService, fileAssociationService);
        LogService logService = new LogService(new HistoryRepository(userDataDirectory));
        RecentArchiveService recentArchiveService = new RecentArchiveService(new RecentArchiveRepository(userDataDirectory));
        LicenseService licenseService = new LicenseService(new LicenseRepository(userDataDirectory), new LicenseApiTool(), new DeviceFingerprintTool());
        LicenseGuardService licenseGuardService = new LicenseGuardService(licenseService);
        FeatureGateService featureGateService = new FeatureGateService(licenseService,
                runtimeServices.paidFeatureAuthorizationService());
        ChecksumTool checksumTool = new ChecksumTool();
        UpdateService updateService = new UpdateService(
                new UpdateConfigRepository(yamlTool),
                new UpdateRepository(userDataDirectory),
                new UpdateApiTool(yamlTool),
                new VersionTool(),
                checksumTool,
                featureGateService,
                runtimeServices.updateSourcePolicyService()
        );

        SafeExtractTool safeExtractTool = new SafeExtractTool();
        JavaZipTool javaZipTool = new JavaZipTool(safeExtractTool);
        FileSystemTool fileSystemTool = new FileSystemTool();
        ExternalEditorTool externalEditorTool = new ExternalEditorTool();
        ArchiveService archiveService = new ArchiveService(javaZipTool, fileSystemTool, logService, checksumTool, externalEditorTool, settingsService);
        if (args.length > 0 && "--batch".equalsIgnoreCase(args[0])) {
            int exitCode = runBatchShellCommand(args, archiveService, checksumTool);
            System.exit(exitCode);
            return;
        }
        if (handleShellCommand(args, archiveService, checksumTool)) {
            return;
        }
        UserDirectoryTool userDirectoryTool = new UserDirectoryTool();

        MainFrame mainFrame = new MainFrame(themeService, languageService, settingsService, logService, flatLafTool, licenseService, featureGateService);
        ArchiveController archiveController = new ArchiveController(archiveService, mainFrame, languageService, logService, settingsService, recentArchiveService, userDirectoryTool);
        mainFrame.setArchiveController(archiveController);
        StartupController startupController = new StartupController(licenseGuardService, updateService, mainFrame);
        mainFrame.setStartupController(startupController);
        mainFrame.showFrame();
        startupController.start();
        openArchiveFromArguments(args, archiveController);
    }

    private static void openArchiveFromArguments(String[] args, ArchiveController archiveController) {
        if (args == null || args.length == 0 || args[0] == null || args[0].isBlank()) {
            return;
        }
        if (args[0].startsWith("--")) {
            return;
        }
        archiveController.openRecentArchive(Path.of(args[0]));
    }

    /**
     * A supported non-interactive entrypoint for automation and real packaged
     * launcher smoke tests. It calls the same service as Explorer's GUI verbs.
     * Usage: --batch <shell-verb> <single-file-or-directory>
     */
    static int runBatchShellCommand(
            String[] args, ArchiveService archiveService, ChecksumTool checksumTool) {
        try {
            if (args == null || args.length != 3
                    || !ExplorerShellCommandService.supports(args[1])) {
                throw new IllegalArgumentException(
                        "Kullanim: --batch <desteklenen Explorer komutu> <dosya>");
            }
            ArchiveOperationResult result = new ExplorerShellCommandService(
                    archiveService, checksumTool).execute(new String[]{args[1], args[2]});
            if (result.success()) {
                System.out.println(result.message());
                return 0;
            }
            System.err.println(result.message());
            return 2;
        } catch (Exception exception) {
            System.err.println("UniZip batch hatasi: " + exception.getMessage());
            return 3;
        }
    }

    /**
     * The Explorer helper process keeps Swing responsive for large ZIPs.
     * Keep the dialog open until the write finishes; closing it cannot safely
     * cancel an active ZIP operation. Cancellation needs explicit core support.
     */
    private static boolean handleShellCommand(
            String[] args, ArchiveService archiveService, ChecksumTool checksumTool) {
        if (args == null || args.length == 0
                || !ExplorerShellCommandService.supports(args[0])) {
            return false;
        }
        JDialog progressDialog = new JDialog((java.awt.Frame) null, "UniZip", false);
        progressDialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        JPanel content = new JPanel(new BorderLayout(12, 12));
        content.setBorder(javax.swing.BorderFactory.createEmptyBorder(16, 16, 16, 16));
        content.add(new JLabel("UniZip islemi suruyor. Lutfen tamamlanmasini bekleyin."),
                BorderLayout.NORTH);
        JProgressBar progressBar = new JProgressBar();
        progressBar.setIndeterminate(true);
        content.add(progressBar, BorderLayout.CENTER);
        progressDialog.setContentPane(content);
        progressDialog.pack();
        progressDialog.setLocationRelativeTo(null);

        SwingWorker<ArchiveOperationResult, Void> worker = new SwingWorker<>() {
            @Override
            protected ArchiveOperationResult doInBackground() throws Exception {
                return new ExplorerShellCommandService(archiveService, checksumTool).execute(args);
            }

            @Override
            protected void done() {
                progressDialog.dispose();
                try {
                    ArchiveOperationResult result = get();
                    JOptionPane.showMessageDialog(null, result.message(), "UniZip",
                            result.success()
                                    ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.ERROR_MESSAGE);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    JOptionPane.showMessageDialog(null,
                            "UniZip islemi beklenirken kesintiye ugradi", "UniZip",
                            JOptionPane.ERROR_MESSAGE);
                } catch (java.util.concurrent.ExecutionException exception) {
                    Throwable cause = exception.getCause() == null
                            ? exception : exception.getCause();
                    JOptionPane.showMessageDialog(null,
                            cause.getMessage() == null ? cause.toString() : cause.getMessage(),
                            "UniZip", JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        worker.execute();
        progressDialog.setVisible(true);
        return true;
    }

}
