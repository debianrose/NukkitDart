package org.debianrose.dartloader;

import cn.nukkit.plugin.PluginBase;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.event.Listener;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.server.ServerCommandEvent;
import cn.nukkit.utils.Config;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

public class yeba extends PluginBase {
    
    private final Map<String, Process> dartProcesses = new ConcurrentHashMap<>();
    private final Map<String, DartPlugin> loadedPlugins = new ConcurrentHashMap<>();
    private Path pluginsDir;
    
    @Override
    public void onEnable() {
        this.pluginsDir = Paths.get(getDataFolder().getParent(), "dart-plugins");
        createDirectories(pluginsDir);
        
        getLogger().info("DartLoader enabled! Scanning for Dart plugins...");
        scanAndLoadPlugins();
    }
    
    @Override
    public void onDisable() {
        getLogger().info("Stopping all Dart plugins...");
        dartProcesses.values().forEach(Process::destroy);
        dartProcesses.clear();
        loadedPlugins.clear();
    }
    
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("dartloader")) {
            if (args.length == 0) {
                sender.sendMessage("DartLoader commands: reload, list, load <name>");
                return true;
            }
            
            switch (args[0].toLowerCase()) {
                case "reload":
                    reloadAllPlugins();
                    sender.sendMessage("All Dart plugins reloaded!");
                    break;
                case "list":
                    sender.sendMessage("Loaded Dart plugins: " + String.join(", ", loadedPlugins.keySet()));
                    break;
                case "load":
                    if (args.length > 1) loadPlugin(args[1]);
                    break;
            }
            return true;
        }
        return false;
    }
    
    private void scanAndLoadPlugins() {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(pluginsDir, "*.{dart,json}")) {
            for (Path entry : stream) {
                if (entry.toString().endsWith(".json")) {
                    loadPluginFromConfig(entry);
                }
            }
        } catch (IOException e) {
            getLogger().error("Error scanning plugins directory", e);
        }
    }
    
    private void loadPluginFromConfig(Path configPath) {
        try {
            Config config = new Config(configPath.toFile(), Config.JSON);
            String name = config.getString("name");
            String mainFile = config.getString("main");
            boolean enabled = config.getBoolean("enabled", true);
            
            if (enabled) {
                loadDartPlugin(name, pluginsDir.resolve(mainFile).toString());
            }
        } catch (Exception e) {
            getLogger().error("Error loading plugin config: " + configPath, e);
        }
    }
    
    private void loadDartPlugin(String name, String dartFile) {
        try {
            ProcessBuilder pb = new ProcessBuilder(
                "dart", "run", dartFile,
                "--server-port", String.valueOf(getServer().getPort()),
                "--plugin-name", name
            );
            
            pb.directory(pluginsDir.toFile());
            pb.redirectErrorStream(true);
            
            Process process = pb.start();
            dartProcesses.put(name, process);
            
            // Чтение вывода Dart процесса
            startOutputReader(name, process);
            
            DartPlugin plugin = new DartPlugin(name, dartFile, process);
            loadedPlugins.put(name, plugin);
            
            getLogger().info("Dart plugin '" + name + "' loaded!");
            
        } catch (Exception e) {
            getLogger().error("Failed to load Dart plugin: " + name, e);
        }
    }
    
    private void startOutputReader(String name, Process process) {
        CompletableFuture.runAsync(() -> {
            try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream()))) {
                
                String line;
                while ((line = reader.readLine()) != null) {
                    getLogger().info("[" + name + "] " + line);
                    
                    // Обработка специальных команд из Dart вывода
                    if (line.startsWith("[NUKKIT]")) {
                        handleDartCommand(name, line.substring(8).trim());
                    }
                }
            } catch (Exception e) {
                getLogger().error("Error reading output from " + name, e);
            }
        });
    }
    
    private void handleDartCommand(String pluginName, String command) {
        // Здесь можно добавить обработку команд от Dart плагинов
        getLogger().info("Dart plugin '" + pluginName + "' sent command: " + command);
    }
    
    private void reloadAllPlugins() {
        loadedPlugins.keySet().forEach(this::reloadPlugin);
    }
    
    private void reloadPlugin(String name) {
        DartPlugin plugin = loadedPlugins.get(name);
        if (plugin != null) {
            plugin.process.destroy();
            dartProcesses.remove(name);
            loadedPlugins.remove(name);
            
            // Небольшая задержка перед перезагрузкой
            getServer().getScheduler().scheduleDelayedTask(this, 
                () -> loadDartPlugin(name, plugin.dartFile), 20);
        }
    }
    
    private void loadPlugin(String name) {
        Path configPath = pluginsDir.resolve(name + ".json");
        if (Files.exists(configPath)) {
            loadPluginFromConfig(configPath);
        }
    }
    
    private void createDirectories(Path path) {
        try {
            Files.createDirectories(path);
        } catch (IOException e) {
            getLogger().error("Failed to create directory: " + path, e);
        }
    }
    
    private static class DartPlugin {
        final String name;
        final String dartFile;
        final Process process;
        
        DartPlugin(String name, String dartFile, Process process) {
            this.name = name;
            this.dartFile = dartFile;
            this.process = process;
        }
    }
}
