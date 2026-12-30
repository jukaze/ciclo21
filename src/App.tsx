import { Download, FileCode2, FileText, History, Bell, Clock, Check } from 'lucide-react';

const FILES = [
  { name: 'Ciclo21.java', href: '/ciclo21/Ciclo21.java', desc: 'Java puro (android.*), sem Gradle/AndroidX' },
  { name: 'AndroidManifest.xml', href: '/ciclo21/AndroidManifest.xml', desc: 'Activities, BackupAgent e Receivers' },
  { name: 'Makefile', href: '/ciclo21/Makefile', desc: 'Compilação direta com Temurin JDK 17 + SDK 35' },
];

export default function App() {
  return (
    <div className="min-h-screen bg-[#19181A] text-[#FCFCFA] flex items-center justify-center p-6">
      <main className="w-full max-w-md space-y-5">
        <div className="rounded-3xl bg-[#221F22] border border-[#3D3A3E] p-6 space-y-5">
          <div className="flex items-center gap-3">
            <div className="h-11 w-11 rounded-2xl bg-[#2D2A2E] border border-[#3D3A3E] flex items-center justify-center">
              <div className="h-5 w-5 rounded-full border-2 border-[#FF6188] flex items-center justify-center">
                <div className="h-1.5 w-2.5 rounded-full bg-[#A9DC76]" />
              </div>
            </div>
            <div>
              <h1 className="text-xl font-bold tracking-tight">Ciclo 21 Android</h1>
              <p className="text-xs text-[#939293]">Código-fonte atualizado • Monokai Pro</p>
            </div>
          </div>

          <a
            href="/ciclo21_android_src.zip"
            download="ciclo21_android_src.zip"
            className="w-full inline-flex items-center justify-center gap-2 rounded-2xl bg-[#A9DC76] text-[#19181A] font-bold text-sm py-3.5 px-5 transition-transform active:scale-[0.97] hover:brightness-105"
          >
            <Download className="h-4 w-4" />
            Baixar ZIP do código-fonte
          </a>

          <div className="grid grid-cols-3 gap-2 pt-1">
            <div className="rounded-2xl bg-[#2D2A2E] border border-[#3D3A3E] p-3 text-center">
              <History className="h-4 w-4 mx-auto text-[#A9DC76] mb-1" />
              <div className="text-[11px] font-semibold">Histórico</div>
            </div>
            <div className="rounded-2xl bg-[#2D2A2E] border border-[#3D3A3E] p-3 text-center">
              <Bell className="h-4 w-4 mx-auto text-[#78DCE8] mb-1" />
              <div className="text-[11px] font-semibold">Aviso 3h</div>
            </div>
            <div className="rounded-2xl bg-[#2D2A2E] border border-[#3D3A3E] p-3 text-center">
              <Clock className="h-4 w-4 mx-auto text-[#FC9867] mb-1" />
              <div className="text-[11px] font-semibold">Editável</div>
            </div>
          </div>

          <div className="space-y-2">
            {FILES.map((file) => (
              <a
                key={file.name}
                href={file.href}
                download={file.name}
                className="flex items-center gap-3 rounded-2xl bg-[#2D2A2E] border border-[#3D3A3E] px-4 py-3 hover:border-[#5B595C] transition-colors"
              >
                {file.name.endsWith('.java') ? (
                  <FileCode2 className="h-4 w-4 text-[#FF6188] shrink-0" />
                ) : (
                  <FileText className="h-4 w-4 text-[#AB9DF2] shrink-0" />
                )}
                <div className="min-w-0 flex-1">
                  <div className="text-sm font-semibold truncate">{file.name}</div>
                  <div className="text-[11px] text-[#939293] truncate">{file.desc}</div>
                </div>
                <Download className="h-3.5 w-3.5 text-[#939293] shrink-0" />
              </a>
            ))}
          </div>

          <div className="flex items-center gap-2 rounded-2xl bg-[#19181A] border border-[#3D3A3E] px-4 py-2.5 text-xs text-[#939293]">
            <Check className="h-3.5 w-3.5 text-[#A9DC76] shrink-0" />
            <code className="text-[#FCFCFA]">make</code>
            <span>compila o APK direto na raiz</span>
          </div>
        </div>
      </main>
    </div>
  );
}
