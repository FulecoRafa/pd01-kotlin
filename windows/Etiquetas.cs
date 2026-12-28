// SPDX-License-Identifier: GPL-3.0-or-later
// Abre a pagina de etiquetas numa janela propria do Edge (ou do Chrome), que ja sabem falar Bluetooth.
// A pagina vai dentro do .exe e e servida so para este computador.
using System;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Reflection;
using System.Text;
using System.Threading;
using System.Windows.Forms;

static class Etiquetas
{
    [STAThread]
    static int Main(string[] args)
    {
        byte[] pagina;
        using (var s = Assembly.GetExecutingAssembly().GetManifestResourceStream("index.html"))
        using (var m = new MemoryStream()) { s.CopyTo(m); pagina = m.ToArray(); }

        var servidor = new TcpListener(IPAddress.Loopback, 0);
        servidor.Start();
        string endereco = "http://localhost:" + ((IPEndPoint)servidor.LocalEndpoint).Port + "/";
        new Thread(() => { while (true) { var c = servidor.AcceptTcpClient(); ThreadPool.QueueUserWorkItem(_ => Atender(c, pagina)); } })
        { IsBackground = true }.Start();

        if (args.Length == 1 && args[0] == "--testar")
        {
            using (var w = new WebClient()) return w.DownloadData(endereco).Length == pagina.Length ? 0 : 1;
        }
        string navegador = Achar();
        if (navegador == null)
        {
            MessageBox.Show("Instale o Microsoft Edge ou o Google Chrome para usar as etiquetas.", "Etiquetas");
            return 1;
        }
        // Perfil separado: o processo do navegador so termina quando esta janela fecha.
        string perfil = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Etiquetas");
        var p = Process.Start(new ProcessStartInfo(navegador,
            "--app=" + endereco + " --user-data-dir=\"" + perfil + "\" --window-size=960,820 --no-first-run --no-default-browser-check")
            { UseShellExecute = false });
        p.WaitForExit();
        return 0;
    }

    static string Achar()
    {
        string[] raizes = { "ProgramFiles(x86)", "ProgramFiles", "LocalAppData" };
        string[] programas = { @"Microsoft\Edge\Application\msedge.exe", @"Google\Chrome\Application\chrome.exe" };
        foreach (var programa in programas)
            foreach (var raiz in raizes)
            {
                string caminho = Path.Combine(Environment.GetEnvironmentVariable(raiz) ?? "", programa);
                if (File.Exists(caminho)) return caminho;
            }
        return null;
    }

    static void Atender(TcpClient cliente, byte[] pagina)
    {
        try
        {
            using (cliente)
            using (var rede = cliente.GetStream())
            {
                rede.ReadTimeout = 5000;
                var leitor = new StreamReader(rede, Encoding.ASCII);
                string pedido = leitor.ReadLine() ?? "", linha;
                while (!string.IsNullOrEmpty(linha = leitor.ReadLine())) { }
                bool achou = pedido.StartsWith("GET / ");
                byte[] corpo = achou ? pagina : new byte[0];
                byte[] topo = Encoding.ASCII.GetBytes("HTTP/1.1 " + (achou ? "200 OK" : "404 Not Found")
                    + "\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + corpo.Length + "\r\nConnection: close\r\n\r\n");
                rede.Write(topo, 0, topo.Length);
                rede.Write(corpo, 0, corpo.Length);
            }
        }
        catch (IOException) { } // o navegador desistiu da conexao
    }
}
