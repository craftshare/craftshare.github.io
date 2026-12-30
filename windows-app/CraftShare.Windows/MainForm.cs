using System.Drawing;

namespace CraftShare.Windows;

internal sealed class MainForm : Form
{
    private static readonly Color Background = Color.FromArgb(12, 18, 27);
    private static readonly Color Surface = Color.FromArgb(20, 30, 42);
    private static readonly Color Input = Color.FromArgb(11, 18, 26);
    private static readonly Color Accent = Color.FromArgb(63, 211, 188);
    private readonly TextBox group = new() { PlaceholderText = "https://your-group.workers.dev" };
    private readonly TextBox username = new() { PlaceholderText = "Username" };
    private readonly TextBox password = new() { PlaceholderText = "Password", UseSystemPasswordChar = true };
    private readonly TextBox address = new() { PlaceholderText = "your-java-tunnel.ply.gg:port" };
    private readonly ComboBox servers = new() { DropDownStyle = ComboBoxStyle.DropDownList, Enabled = false };
    private readonly CheckBox bedrock = new() { Text = "Enable Bedrock crossplay (Geyser + Floodgate)", AutoSize = true, ForeColor = Color.FromArgb(201, 216, 229), Enabled = false };
    private readonly Button login = ButtonOf("Sign in", true);
    private readonly Button load = ButtonOf("Load server", false);
    private readonly Button start = ButtonOf("Start hosting", true);
    private readonly Button stop = ButtonOf("Stop and save", false);
    private readonly CheckBox eula = new() { Text = "I accept the Minecraft EULA", AutoSize = true, ForeColor = Color.FromArgb(201, 216, 229) };
    private readonly Label status = new() { Text = "Sign in with the account issued by your group owner.", Dock = DockStyle.Fill, AutoEllipsis = true, ForeColor = Color.FromArgb(173, 194, 211), TextAlign = ContentAlignment.MiddleLeft };
    private readonly TextBox console = new() { Multiline = true, ReadOnly = true, ScrollBars = ScrollBars.Vertical, Dock = DockStyle.Fill, BackColor = Input, ForeColor = Color.FromArgb(204, 219, 232), BorderStyle = BorderStyle.None, Font = new Font("Consolas", 9) };
    private CraftShareClient? api;
    private ServerHost? host;
    private ServerStore? store;
    private ServerSettings? currentSettings;
    private readonly CancellationTokenSource lifetime = new();
    private bool closeAfterStop;

    public MainForm()
    {
        Text = "CraftShare";
        MinimumSize = new Size(820, 680);
        Size = new Size(980, 790);
        StartPosition = FormStartPosition.CenterScreen;
        BackColor = Background;
        ForeColor = Color.FromArgb(234, 242, 249);
        Font = new Font("Segoe UI", 9.5f);

        var root = new TableLayoutPanel { Dock = DockStyle.Fill, Padding = new Padding(26, 20, 26, 22), ColumnCount = 1, RowCount = 5, BackColor = Background };
        root.RowStyles.Add(new RowStyle(SizeType.Absolute, 90));
        root.RowStyles.Add(new RowStyle(SizeType.Absolute, 204));
        root.RowStyles.Add(new RowStyle(SizeType.Absolute, 172));
        root.RowStyles.Add(new RowStyle(SizeType.Absolute, 48));
        root.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        Controls.Add(root);

        var hero = new Panel { Dock = DockStyle.Fill };
        hero.Controls.Add(new Label { Text = "CRAFTSHARE", Dock = DockStyle.Top, Height = 42, Font = new Font("Segoe UI Semibold", 23), ForeColor = Accent });
        hero.Controls.Add(new Label { Text = "Your shared world, hosted from this PC.", Dock = DockStyle.Top, Height = 28, Font = new Font("Segoe UI", 10), ForeColor = Color.FromArgb(151, 174, 194) });
        root.Controls.Add(hero, 0, 0);

        var account = Card("ACCOUNT ACCESS", "Your app ID is already linked to your username.");
        var authFields = new TableLayoutPanel { Dock = DockStyle.Fill, ColumnCount = 2, RowCount = 3, Padding = new Padding(0, 8, 0, 0), BackColor = Surface };
        authFields.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 50));
        authFields.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 50));
        authFields.RowStyles.Add(new RowStyle(SizeType.Absolute, 48));
        authFields.RowStyles.Add(new RowStyle(SizeType.Absolute, 48));
        authFields.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        var groupField = Field("GROUP WORKER URL", group);
        authFields.Controls.Add(groupField, 0, 0); authFields.SetColumnSpan(groupField, 2);
        authFields.Controls.Add(Field("USERNAME", username), 0, 1);
        authFields.Controls.Add(Field("PASSWORD", password), 1, 1);
        var loginBar = new FlowLayoutPanel { Dock = DockStyle.Fill, FlowDirection = FlowDirection.LeftToRight, BackColor = Surface };
        loginBar.Controls.Add(login);
        authFields.Controls.Add(loginBar, 0, 2); authFields.SetColumnSpan(loginBar, 2);
        account.Controls.Add(authFields);
        root.Controls.Add(account, 0, 1);

        var hosting = Card("SERVER HOST", "Choose a shared server and its public Java tunnel.");
        var hostFields = new TableLayoutPanel { Dock = DockStyle.Fill, ColumnCount = 2, RowCount = 4, Padding = new Padding(0, 8, 0, 0), BackColor = Surface };
        hostFields.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 50));
        hostFields.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 50));
        hostFields.RowStyles.Add(new RowStyle(SizeType.Absolute, 48));
        hostFields.RowStyles.Add(new RowStyle(SizeType.Absolute, 32));
        hostFields.RowStyles.Add(new RowStyle(SizeType.Absolute, 30));
        hostFields.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        hostFields.Controls.Add(Field("SHARED SERVER", servers), 0, 0);
        hostFields.Controls.Add(Field("PLAYIT JAVA ADDRESS", address), 1, 0);
        hostFields.Controls.Add(bedrock, 0, 1); hostFields.SetColumnSpan(bedrock, 2);
        hostFields.Controls.Add(eula, 0, 2);
        var actionBar = new FlowLayoutPanel { Dock = DockStyle.Fill, FlowDirection = FlowDirection.RightToLeft, WrapContents = false, BackColor = Surface };
        actionBar.Controls.Add(start); actionBar.Controls.Add(stop); actionBar.Controls.Add(load);
        hostFields.Controls.Add(actionBar, 0, 3); hostFields.SetColumnSpan(actionBar, 2);
        hosting.Controls.Add(hostFields);
        root.Controls.Add(hosting, 0, 2);

        var state = new Panel { Dock = DockStyle.Fill, BackColor = Surface, Padding = new Padding(14, 0, 14, 0), Margin = new Padding(0, 0, 0, 10) };
        state.Controls.Add(status);
        root.Controls.Add(state, 0, 3);

        var output = Card("LIVE CONSOLE", "Server startup, connection, and save progress.");
        output.Controls.Add(console);
        root.Controls.Add(output, 0, 4);

        login.Click += async (_, _) => await SignInAsync();
        load.Click += async (_, _) => await LoadServerAsync();
        start.Click += async (_, _) => await StartServerAsync();
        stop.Click += async (_, _) => await StopServerAsync();
        eula.CheckedChanged += (_, _) => UpdateButtons();
        bedrock.CheckedChanged += BedrockCheckChanged;
        servers.SelectedIndexChanged += (_, _) => { store = null; currentSettings = null; SetBedrockChecked(false); bedrock.Enabled = false; UpdateButtons(); };
        FormClosing += OnClosing;
        AddLog("Only changed server files are uploaded when hosting stops.");
        AddLog("Playit starts with the server. First use still needs the one-time agent claim and tunnel setup.");
    }

    private static Button ButtonOf(string text, bool primary) => new()
    {
        Text = text, AutoSize = true, Height = 34, FlatStyle = FlatStyle.Flat,
        BackColor = primary ? Color.FromArgb(40, 157, 143) : Color.FromArgb(29, 43, 57),
        ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 9),
        Padding = new Padding(12, 0, 12, 0), Margin = new Padding(0, 2, 8, 0),
        FlatAppearance = { BorderSize = primary ? 0 : 1, BorderColor = Color.FromArgb(54, 72, 89) }
    };

    private static Panel Card(string title, string subtitle)
    {
        var card = new Panel { Dock = DockStyle.Fill, Padding = new Padding(16, 12, 16, 12), BackColor = Surface, Margin = new Padding(0, 0, 0, 12) };
        card.Controls.Add(new Label { Text = subtitle, Dock = DockStyle.Top, Height = 21, ForeColor = Color.FromArgb(145, 168, 188), Font = new Font("Segoe UI", 9) });
        card.Controls.Add(new Label { Text = title, Dock = DockStyle.Top, Height = 21, ForeColor = Accent, Font = new Font("Segoe UI Semibold", 9) });
        return card;
    }

    private static Panel Field(string label, Control input)
    {
        var field = new Panel { Dock = DockStyle.Fill, Padding = new Padding(0, 0, 12, 4), BackColor = Surface };
        field.Controls.Add(new Label { Text = label, Dock = DockStyle.Top, Height = 17, ForeColor = Color.FromArgb(132, 156, 177), Font = new Font("Segoe UI Semibold", 8) });
        input.Dock = DockStyle.Bottom;
        input.Margin = new Padding(0);
        if (input is TextBox text)
        {
            text.BackColor = Input; text.ForeColor = Color.FromArgb(232, 241, 248);
            text.BorderStyle = BorderStyle.FixedSingle; text.Font = new Font("Segoe UI", 10);
        }
        if (input is ComboBox combo)
        {
            combo.BackColor = Input; combo.ForeColor = Color.FromArgb(232, 241, 248); combo.FlatStyle = FlatStyle.Flat;
        }
        field.Controls.Add(input);
        return field;
    }

    private async Task SignInAsync()
    {
        login.Enabled = false;
        try
        {
            api?.Dispose();
            api = new CraftShareClient();
            await api.LoginAsync(group.Text, username.Text.Trim(), password.Text, lifetime.Token);
            var releases = await api.ListServersAsync(lifetime.Token);
            ServerStore.CleanupLocalStores(api.GroupKey, releases.Select(x => x.Tag));
            servers.Items.Clear();
            foreach (var release in releases.OrderBy(x => x.Name, StringComparer.OrdinalIgnoreCase)) servers.Items.Add(release);
            servers.DisplayMember = nameof(ServerRelease.Name);
            servers.Enabled = releases.Count > 0;
            SetStatus(releases.Count == 0 ? "Signed in, but no server host grant was found for this username." : "Signed in. Choose the shared server to host.");
            if (servers.Items.Count > 0) servers.SelectedIndex = 0;
            AddLog($"Signed in as {api.Username}; found {releases.Count} server(s).");
        }
        catch (Exception e) { ShowError(e); }
        finally { login.Enabled = true; UpdateButtons(); }
    }

    private async Task LoadServerAsync()
    {
        if (api is null || servers.SelectedItem is not ServerRelease selected) return;
        api.SetServer(selected.Tag);
        load.Enabled = false;
        try
        {
            var selectedStore = new ServerStore(api, selected.Tag, SetStatus);
            ServerSettings settings = await selectedStore.SyncAsync(lifetime.Token);
            string role = await api.GetRoleAsync(selected.Tag, lifetime.Token);
            store = selectedStore;
            currentSettings = settings;
            SetBedrockChecked(settings.Bedrock);
            bedrock.Enabled = role == "owner";
            if (role != "owner") bedrock.Text = "Bedrock crossplay (server owner controls this setting)";
            AddLog($"Fetched {selected.Name} ({settings.Loader}, Minecraft {settings.Version}).");
            SetStatus("Server loaded. Set Bedrock if you own it, then start hosting.");
        }
        catch (Exception e) { ShowError(e); }
        finally { load.Enabled = true; UpdateButtons(); }
    }

    private async Task StartServerAsync()
    {
        if (api is null || store is null || currentSettings is null || servers.SelectedItem is not ServerRelease) return;
        start.Enabled = false; load.Enabled = false; bedrock.Enabled = false;
        try
        {
            var settings = currentSettings with { Bedrock = bedrock.Checked };
            host = new ServerHost(api, store, settings, api.Username, SetStatus, AddLog);
            host.Finished += OnHostFinished;
            SetStatus("Starting Playit agent...");
            await PlayitAgent.StartAsync(AddLog, SetStatus, lifetime.Token);
            await host.StartAsync(address.Text.Trim(), eula.Checked, lifetime.Token);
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
        load.Enabled = signed && servers.SelectedItem is ServerRelease && host?.IsRunning != true;
        start.Enabled = signed && store is not null && currentSettings is not null && eula.Checked && host?.IsRunning != true;
        if (api?.ServerRole == "owner" && host?.IsRunning != true) bedrock.Enabled = store is not null;
        stop.Enabled = host?.IsRunning == true;
    }

    private async Task BedrockChangedAsync()
    {
        if (store is null || api?.ServerRole != "owner" || host?.IsRunning == true) return;
        bedrock.Enabled = false;
        try
        {
            await store.SetBedrockAsync(bedrock.Checked, lifetime.Token);
            SetStatus(bedrock.Checked
                ? "Bedrock saved. Geyser and Floodgate will be enabled at next host start."
                : "Bedrock disabled and saved to the shared server.");
        }
        catch (Exception e)
        {
            SetStatus("Could not save Bedrock setting: " + e.Message);
        }
        finally { bedrock.Enabled = api?.ServerRole == "owner" && host?.IsRunning != true; }
    }

    private void SetBedrockChecked(bool value)
    {
        updatingBedrock = true;
        bedrock.Checked = value;
        updatingBedrock = false;
    }

    private bool updatingBedrock;
    private async void BedrockCheckChanged(object? sender, EventArgs e)
    {
        if (!updatingBedrock) await BedrockChangedAsync();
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
