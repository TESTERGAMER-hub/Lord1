import asyncio
import io
import re

import aiohttp
import discord
from discord.ext import commands

import scriptgen

COLOR = 0x5865F2
COLOR_OK = 0x57F287
COLOR_ERR = 0xED4245
REPLY_TIMEOUT = 120


def embed(title, desc, color=COLOR):
    e = discord.Embed(title=title, description=desc, color=color)
    e.set_footer(text=scriptgen.TOOL_NAME)
    return e


async def ask(ctx, prompt_embed):
    """Envia o painel e espera a próxima mensagem do mesmo autor no mesmo canal."""
    await ctx.send(embed=prompt_embed)

    def check(m):
        return m.author.id == ctx.author.id and m.channel.id == ctx.channel.id and m.content.strip()

    try:
        msg = await ctx.bot.wait_for("message", check=check, timeout=REPLY_TIMEOUT)
    except asyncio.TimeoutError:
        await ctx.send(embed=embed("⏱️ Tempo esgotado", "Use `+exploit` de novo para recomeçar.", COLOR_ERR))
        return None
    return msg.content.strip()


async def fetch_game(place_id):
    """APIs públicas do Roblox. Retorna dict ou None."""
    timeout = aiohttp.ClientTimeout(total=10)
    async with aiohttp.ClientSession(timeout=timeout) as s:
        async with s.get(f"https://apis.roblox.com/universes/v1/places/{place_id}/universe") as r:
            if r.status != 200:
                return None
            universe_id = (await r.json()).get("universeId")
        if not universe_id:
            return None
        async with s.get(f"https://games.roblox.com/v1/games?universeIds={universe_id}") as r:
            if r.status != 200:
                return None
            data = (await r.json()).get("data") or []
        if not data:
            return None
        g = data[0]
        icon = None
        try:
            async with s.get("https://thumbnails.roblox.com/v1/games/icons"
                             f"?universeIds={universe_id}&size=256x256&format=Png") as r:
                if r.status == 200:
                    t = (await r.json()).get("data") or []
                    icon = t[0].get("imageUrl") if t else None
        except Exception:
            pass
        return {
            "name": g.get("name", "Desconhecido"),
            "creator": (g.get("creator") or {}).get("name", "?"),
            "playing": g.get("playing", 0),
            "visits": g.get("visits", 0),
            "max_players": g.get("maxPlayers", "?"),
            "place_id": place_id,
            "universe_id": universe_id,
            "icon": icon,
        }


class UIView(discord.ui.View):
    def __init__(self, author_id, game, features):
        super().__init__(timeout=300)
        self.author_id, self.game, self.features = author_id, game, features

    @discord.ui.select(
        placeholder="Escolha a UI do script",
        options=[
            discord.SelectOption(label="Rayfield", value="rayfield", description="Interface Rayfield"),
            discord.SelectOption(label="WindUI", value="windui", description="Interface WindUI"),
        ],
    )
    async def pick(self, interaction: discord.Interaction, select: discord.ui.Select):
        if interaction.user.id != self.author_id:
            await interaction.response.send_message("Esse painel não é seu.", ephemeral=True)
            return
        ui = select.values[0]
        script = scriptgen.build_script(ui, self.game["name"], self.features)
        slug = re.sub(r"[^a-z0-9]+", "_", self.game["name"].lower()).strip("_")[:30] or "script"
        file = discord.File(io.BytesIO(script.encode("utf-8")), filename=f"{slug}_{ui}.lua")

        steps = (
            f"**1.** Abra o jogo **{self.game['name']}** (PlaceId `{self.game['place_id']}`).\n"
            "**2.** Abra seu executor e cole o conteúdo do arquivo `.lua` anexado.\n"
            "**3.** Execute. A janela da UI abre com as funções escolhidas.\n\n"
            "**Para funções específicas do jogo** (dar item, farm, auto-coletar):\n"
            "• Use o **Dex Explorer** e procure em `Workspace` e `ReplicatedStorage` o objeto ou "
            "RemoteEvent/RemoteFunction que o jogo usa.\n"
            "• Anote o caminho exato (ex.: `Workspace.Pasta.Objeto`) e use `FindFirstChild` com checagem de `nil`.\n"
            "• Traga o caminho aqui e peça no `+exploit` que eu monto a função em cima dele."
        )
        e = embed(f"✅ Script pronto ({ui.capitalize()})", steps, COLOR_OK)
        e.add_field(name="Funções incluídas", value="\n".join(f"• {scriptgen.FEATURE_LABELS[f]}" for f in self.features))
        await interaction.response.send_message(embed=e, file=file)


def build_bot(app_id, log, set_status):
    """Cria um bot novo (um bot fechado não pode ser reaproveitado)."""
    intents = discord.Intents.default()
    intents.message_content = True  # também ativar no Developer Portal

    bot = commands.Bot(
        command_prefix="+",
        intents=intents,
        help_command=None,
        case_insensitive=True,
        application_id=int(app_id) if app_id else None,
    )

    @bot.event
    async def on_ready():
        log(f"conectado como {bot.user} em {len(bot.guilds)} servidor(es)")
        set_status(f"online como {bot.user}")
        await bot.change_presence(activity=discord.Game("+ajuda"))

    @bot.event
    async def on_command_error(ctx, error):
        if isinstance(error, commands.CommandNotFound):
            return
        log(f"erro em {ctx.command}: {error!r}")

    @bot.command(name="ajuda")
    async def ajuda(ctx):
        e = embed("📖 Painel de Ajuda", "Prefixo: `+`  •  Os comandos não diferenciam maiúsculas de minúsculas.")
        e.add_field(name="ℹ️ Geral", value="`+ajuda` — mostra este painel", inline=False)
        e.add_field(
            name="🧩 Scripts",
            value="`+exploit` — envie o link do jogo, descreva as funções e escolha a UI (Rayfield ou WindUI)",
            inline=False,
        )
        e.add_field(
            name="⚙️ Funções disponíveis no gerador",
            value="\n".join(f"• {v}" for v in scriptgen.FEATURE_LABELS.values()),
            inline=False,
        )
        await ctx.send(embed=e)

    @bot.command(name="exploit")
    async def exploit(ctx):
        link = await ask(ctx, embed("🎮 Passo 1 — Jogo", "Escreva aqui o **link do jogo** do Roblox.\nExemplo: `https://www.roblox.com/games/123456/Nome`"))
        if link is None:
            return
        place_id = scriptgen.extract_place_id(link)
        if place_id is None:
            await ctx.send(embed=embed("❌ Link inválido", "Não achei um PlaceId nesse link. Use `+exploit` de novo.", COLOR_ERR))
            return

        async with ctx.typing():
            try:
                game = await fetch_game(place_id)
            except (aiohttp.ClientError, asyncio.TimeoutError):
                game = None
        if game is None:
            await ctx.send(embed=embed("❌ Falha na análise", "Não consegui consultar esse jogo na API do Roblox. Confira o link e tente de novo.", COLOR_ERR))
            return

        info = embed(f"🔎 Análise: {game['name']}", "Dados obtidos das APIs públicas do Roblox.")
        info.add_field(name="Criador", value=game["creator"])
        info.add_field(name="Jogando agora", value=f"{game['playing']:,}")
        info.add_field(name="Visitas", value=f"{game['visits']:,}")
        info.add_field(name="Máx. jogadores", value=str(game["max_players"]))
        info.add_field(name="PlaceId / UniverseId", value=f"`{game['place_id']}` / `{game['universe_id']}`")
        if game["icon"]:
            info.set_thumbnail(url=game["icon"])
        await ctx.send(embed=info)

        funcs = "\n".join(f"• {v}" for v in scriptgen.FEATURE_LABELS.values())
        request = await ask(ctx, embed("✍️ Passo 2 — Funções", f"Escreva **o que você quer no script**.\n\nDisponíveis:\n{funcs}\n\nEx.: `velocidade, pulo infinito e esp`"))
        if request is None:
            return
        features = scriptgen.match_features(request)
        if not features:
            await ctx.send(embed=embed("⚠️ Nada reconhecido", f"Não encontrei nenhuma função conhecida em: `{request[:100]}`.\nUse `+exploit` de novo com uma das funções da lista.", COLOR_ERR))
            return

        view = UIView(ctx.author.id, game, features)
        await ctx.send(
            embed=embed("🎨 Passo 3 — UI", "Funções reconhecidas:\n" + "\n".join(f"• {scriptgen.FEATURE_LABELS[f]}" for f in features) + "\n\nEscolha a biblioteca de UI abaixo."),
            view=view,
        )

    return bot
