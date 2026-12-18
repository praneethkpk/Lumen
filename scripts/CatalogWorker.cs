using System;
using System.Data.OleDb;
using System.Text;

// One local read-only catalog connection. Lumen writes one UTF-8/base64 request per line.
internal static class CatalogWorker {
    static int Main() {
        try {
            using (var db = new OleDbConnection("Provider=Search.CollatorDSO;Extended Properties=Application=Windows;")) {
                db.Open();
                using (var cmd = db.CreateCommand()) {
                    cmd.CommandTimeout = 2;
                    cmd.CommandText = "SELECT TOP 1 System.ItemUrl FROM SYSTEMINDEX";
                    using (var probe = cmd.ExecuteReader()) {}
                    Console.WriteLine("ready");
                    string line;
                    while ((line = Console.ReadLine()) != null) {
                        try {
                            string sql = Encoding.UTF8.GetString(Convert.FromBase64String(line));
                            if (!sql.StartsWith("SELECT TOP ", StringComparison.Ordinal)
                                    || !sql.Contains(" FROM SYSTEMINDEX WHERE SCOPE='file:' AND "))
                                throw new FormatException();
                            cmd.CommandText = sql;
                            using (var rows = cmd.ExecuteReader()) {
                                while (rows.Read()) {
                                    if (rows.IsDBNull(0) || rows.IsDBNull(1)) continue;
                                    long attr = Convert.ToInt64(rows.GetValue(1));
                                    if ((attr & 6) != 0) continue;
                                    string kind = (attr & 16) == 0 ? "F" : "D";
                                    Console.WriteLine(kind + Convert.ToBase64String(Encoding.UTF8.GetBytes(rows.GetString(0))));
                                }
                            }
                        } catch (Exception) { Console.WriteLine("error"); }
                        Console.WriteLine(".");
                    }
                }
            }
            return 0;
        } catch (Exception) { return 1; }
    }
}
