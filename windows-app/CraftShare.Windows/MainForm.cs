using System.Drawing;

namespace CraftShare.Windows;

internal sealed class MainForm : Form
{
    private readonly TextBox group = new() { PlaceholderText = "https://your-group.workers.dev", Dock = DockStyle.Fill };
    private readonly TextBox username = new() { PlaceholderText = "CraftShare username", Dock = DockStyle.Fill };
    private readonly TextBox password = new() { PlaceholderText = "Password", UseSystemPasswordChar = true, Dock = DockStyle.Fill };
    private readonly TextBox appId = new() { PlaceholderText = "App ID issued by your group owner", Dock = DockStyle.Fill };
    private readonly TextBox address = new() { PlaceholderText = "your-java-tunnel.ply.gg:port", Dock = DockStyle.Fill };
    private readonly ComboBox servers = new() { DropDownStyle = ComboBoxStyle.DropDownList, Dock = DockStyle.Fill, Enabled = false };
    private readonly Button login = new() { Text = "Sign in and load servers", AutoSize = true };
    private readonly Button start = new() { Text = "Fetch and start server", AutoSize = true, Enabled = false };
    private readonly Button stop = new() { Text = "Stop and save changes", AutoSize = true, Enabled = false };
    private readonly CheckBox eula = new() { Text = "I accept the Minecraft EULA", AutoSize = true };
    private readonly Label status = new() { Text = "Sign in with the username, password, and app ID issued by your group owner.", AutoSize = true, ForeColor = Color.FromArgb(160, 183, 204) };
    private readonly TextBox console = new() { Multiline = true, ReadOnly = true, ScrollBars = ScrollBars.Vertical, Dock = DockStyle.Fill, BackColor = Color.FromArgb(9, 15, 22), ForeColor = Color.FromArgb(205, 220, 235), Font = new Font("Consolas", 9) };
    private CraftShareClient? api;
    private ServerHost? host;
    private ServerStore? store;
    private readonly CancellationTokenSource lifetime = new();
    private bool closeAfterStop;

    public MainForm()
    {
        Text = "CraftShare Server Host";
        MinimumSize = new Size(760, 620);
        Size = new Size(900, 720);
        StartPosition = FormStartPosition.CenterScreen;
        BackColor = Color.FromArgb(13, 21, 30);
        ForeColor = Color.FromArgb(232, 241, 248);
        Font = new Font("Segoe UI", 10);

        var root = new TableLayoutPanel { Dock = DockStyle.Fill, Padding = new Padding(22), ColumnCount = 1, RowCount = 4 };
        root.RowStyles.Add(new RowStyle(SizeType.Absolute, 54));
        root.RowStyles.Add(new RowStyle(SizeType.Absolute, 294));
        root.RowStyles.Add(new RowStyle(SizeType.Absolute, 40));
        root.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        Controls.Add(root);

        var title = new Label { Text = "CRAFTSHARE  /  WINDOWS HOST", Dock = DockStyle.Fill, Font = new Font("Segoe UI Semibold", 16), ForeColor = Color.FromArgb(71, 215, 194), TextAlign = ContentAlignment.MiddleLeft };
        root.Controls.Add(title, 0, 0);

        var panel = new TableLayoutPanel { Dock = DockStyle.Fill, ColumnCount = 2, RowCount = 8, Padding = new Padding(14), BackColor = Color.FromArgb(20, 31, 43) };
        panel.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 170));
        panel.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        for (int i = 0; i < 6; i++) panel.RowStyles.Add(new RowStyle(SizeType.Absolute, 32));
        panel.RowStyles.Add(new RowStyle(SizeType.Absolute, 30));
        panel.RowStyles.Add(new RowStyle(SizeType.Absolute, 38));
        AddField(panel, 0, "Group Worker URL", group);
        AddField(panel, 1, "Username", username);
        AddField(panel, 2, "Password", password);
        AddField(panel, 3, "Custom app ID", appId);
        AddField(panel, 4, "Shared server", servers);
        AddField(panel, 5, "Playit Java tunnel", address);
        panel.Controls.Add(eula, 1, 6);
        var buttonBar = new FlowLayoutPanel { Dock = DockStyle.Fill, FlowDirection = FlowDirection.LeftToRight, WrapContents = false };
        buttonBar.Controls.Add(login);
        buttonBar.Controls.Add(start);
        buttonBar.Controls.Add(stop);
        panel.Controls.Add(buttonBar, 1, 7);
        panel.Controls.Add(new Label { Text = "", Dock = DockStyle.Fill }, 0, 7);
        root.Controls.Add(panel, 0, 1);

        root.Controls.Add(status, 0, 2);
        root.Controls.Add(console, 0, 3);
        login.Click += async (_, _) => await SignInAsync();
        start.Click += async (_, _) => await StartServerAsync();
        stop.Click += async (_, _) => await StopServerAsync();
        eula.CheckedChanged += (_, _) => UpdateButtons();
        servers.SelectedIndexChanged += (_, _) => UpdateButtons();
        FormClosing += OnClosing;
        AddLog("The app downloads the shared server, then uploads only changed server buckets when it stops.");
        AddLog("For Bedrock, the group owner must enable Bedrock crossplay and configure the Playit NetherNet tunnel once.");
    }

    private static void AddField(TableLayoutPanel panel, int row, string label, Control control)
    {
        panel.Controls.Add(new Label { Text = label, Dock = DockStyle.Fill, TextAlign = ContentAlignment.MiddleLeft, ForeColor = Color.FromArgb(160, 183, 204) }, 0, row);
        panel.Controls.Add(control, 1, row);
    }

    private async Task SignInAsync()
    {
        login.Enabled = false;
        try
        {
            api?.Dispose();
            api = new CraftShareClient();
            await api.LoginAsync(group.Text, username.Text.Trim(), password.Text, appId.Text.Trim(), lifetime.Token);
            var releases = await api.ListServersAsync(lifetime.Token);
            servers.Items.Clear();
            foreach (var release in releases.OrderBy(x => x.Name, StringComparer.OrdinalIgnoreCase)) servers.Items.Add(release);
            servers.DisplayMember = nameof(ServerRelease.Name);
            servers.Enabled = releases.Count > 0;
            status.Text = releases.Count == 0 ? "Signed in, but this app account has no server hosting grant yet." : "Signed in as " + api.Username + ". Choose a shared server.";
            if (servers.Items.Count > 0) servers.SelectedIndex = 0;
            AddLog("Signed in as " + api.Username + "; found " + releases.Count + " server(s).");
        }
        catch (Exception e) { ShowError(e); }
        finally { login.Enabled = true; UpdateButtons(); }
    }

    private async Task StartServerAsync()
    {
        if (api is null || servers.SelectedItem is not ServerRelease selected) return;
        api.SetServer(selected.Tag);
        start.Enabled = false;
        try
        {
            store = new ServerStore(api, selected.Tag, SetStatus);
            ServerSettings settings = await store.SyncAsync(lifetime.Token);
            AddLog($"Fetched {selected.Name} ({settings.Loader}, Minecraft {settings.Version}).");
            SetStatus(settings.Bedrock ? "Bedrock crossplay is enabled; verifying plugins." : "Starting Java server runtime.");
            host = new ServerHost(api, store, settings, api.Username, SetStatus, AddLog);
            host.Finished += OnHostFinished;
            await host.StartAsync(address.Text.Trim(), eula.Checked, lifetime.Token);
            stop.Enabled = true;
        }
        catch (Exception e)
        {
            if (host is not null) { host.Finished -= OnHostFinished; await host.DisposeAsync(); host = null; }
            ShowError(e);
        }
        finally { UpdateButtons(); }
    }

    private async Task StopServerAsync()
    {
        if (host is null) return;
        stop.Enabled = false;
        try { await host.StopAsync(lifetime.Token); }
        catch (Exception e) { ShowError(e); }
        finally
        {
            if (host is not null) { host.Finished -= OnHostFinished; await host.DisposeAsync(); host = null; }
            UpdateButtons();
            if (closeAfterStop) Close();
        }
    }

    private void OnHostFinished()
    {
        if (IsDisposed) return;
        BeginInvoke(new Action(() =>
        {
            stop.Enabled = false;
            if (host is not null) { host.Finished -= OnHostFinished; _ = host.DisposeAsync(); host = null; }
            UpdateButtons();
            if (closeAfterStop && !IsDisposed) Close();
        }));
    }

    private void OnClosing(object? sender, FormClosingEventArgs e)
    {
        if (host?.IsRunning != true) { lifetime.Cancel(); api?.Dispose(); return; }
        e.Cancel = true;
        closeAfterStop = true;
        _ = StopServerAsync();
    }

    private void UpdateButtons()
    {
        bool signed = api?.SignedIn == true;
        login.Enabled = host?.IsRunning != true;
        start.Enabled = signed && servers.SelectedItem is ServerRelease && eula.Checked && host?.IsRunning != true;
        stop.Enabled = host?.IsRunning == true;
    }

    private void SetStatus(string value)
    {
        if (IsDisposed) return;
        if (InvokeRequired) { BeginInvoke(new Action(() => SetStatus(value))); return; }
        status.Text = value;
    }

    private void AddLog(string value)
    {
        if (IsDisposed) return;
        if (InvokeRequired) { BeginInvoke(new Action(() => AddLog(value))); return; }
        console.AppendText($"[{DateTime.Now:HH:mm:ss}] {value}{Environment.NewLine}");
        console.SelectionStart = console.TextLength;
        console.ScrollToCaret();
    }

    private void ShowError(Exception error)
    {
        SetStatus(error.Message);
        AddLog("ERROR: " + error.Message);
    }
}
