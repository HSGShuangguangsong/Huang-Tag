r"""
Huang-Tag 官方使用说明视频生成器
- 支持 --edge  （微软神经网络中文女声 zh-CN-XiaoxiaoNeural，秒级生成自然播音配音）
- 支持 --qwen3 （本地 Qwen/Qwen3-TTS-12Hz-0.6B-CustomVoice 离线配音，权重就绪后一键切换）
输出：D:\Desktop\Huang-tag\code\media\huang_tag_guide.mp4（720x1280 竖屏 H.264 + AAC，适合手机端快速加载播放）
"""
import asyncio
import math
import os
import subprocess
import sys
from pathlib import Path
import numpy as np
import soundfile as sf
from PIL import Image, ImageDraw, ImageFont, ImageFilter

SCRATCH = Path(r"C:\Users\2006\.gemini\antigravity-cli\brain\876355a1-b6d3-40d0-ae6b-6549ba2bf674\scratch")
RES_DIR = Path(r"D:\Desktop\Huang-tag\code\android\HuangTagApp\app\src\main\res\drawable-nodpi")
OUT_VIDEO = Path(r"D:\Desktop\Huang-tag\code\media\huang_tag_guide.mp4")
AUDIO_DIR = SCRATCH / "guide_audio"
AUDIO_DIR.mkdir(parents=True, exist_ok=True)
OUT_VIDEO.parent.mkdir(parents=True, exist_ok=True)

W, H = 720, 1280
FPS = 30

SCENES = [
    {
        "id": "01_intro",
        "tag": "01 · 认识设备",
        "title": "欢迎使用 Huang-Tag",
        "subtitle": "小巧轻薄 · 蓝牙 5.4 · 一颗 CR2032 续航半年以上",
        "bullets": [
            "33mm 掌心鹅卵石机身，轻松挂钥匙、背包、遥控器",
            "内置高分贝亥姆霍兹声腔，穿透沙发与被褥清晰可闻",
            "全主流安卓免配对直连，兼容高通、天玑、鸿蒙与三星",
        ],
        "narration": "欢迎使用 Huang-Tag 智能防丢寻物器。它小巧轻薄，仅靠一颗扁平纽扣电池就能长久待机，轻松挂在钥匙、背包或遥控器上，帮你随时快速找回身边的常用物品。",
        "bg": RES_DIR / "bg_cosmic_h.jpg",
        "light": False,
        "accent": (180, 206, 245),
        "visual": "intro",
    },
    {
        "id": "02_setup",
        "tag": "02 · 快速上手",
        "title": "装入电池 · 自动发现",
        "subtitle": "免繁琐配对 · 广播直显剩余电量与电压",
        "bullets": [
            "步骤一：沿底盖凹槽轻轻撬开，正极朝上装入 CR2032",
            "步骤二：打开手机蓝牙与 Huang-Tag，靠近自动扫描上线",
            "无需连接即可实时查看剩余百分比与毫伏电压，低电自动预警",
        ],
        "narration": "首次使用时，只需轻轻打开底盖装入 CR2032 纽扣电池，再打开手机蓝牙和软件，将设备靠近手机即可自动发现。界面会直接显示精确的剩余电量百分比和毫伏电压，电量低于百分之二十时还会贴心提醒更换。",
        "bg": RES_DIR / "bg_season_summer.jpg",
        "light": True,
        "accent": (26, 132, 184),
        "visual": "battery",
    },
    {
        "id": "03_radar",
        "tag": "03 · 精准寻物",
        "title": "倒车雷达响铃 & 震动引导",
        "subtitle": "越靠近滴声越急促 · 手机同步轻震提示",
        "bullets": [
            "点击首页「一键响铃」或「精准寻物」进入全息雷达界面",
            "走动靠近时，距离读数实时刷新，声呐波纹由冷变暖",
            "开启倒车雷达响铃后，越近响声与手机震动越急促，听声辨位",
        ],
        "narration": "找东西时，点开设备卡片即可进入精准寻物雷达。开启倒车雷达响铃后，设备会发出高穿透力的蜂鸣提示音，你越靠近目标，滴滴节奏和手机震动就越急促，哪怕掉进沙发缝里也能迅速听声辨位找到。",
        "bg": RES_DIR / "bg_cosmic_h.jpg",
        "light": False,
        "accent": (173, 240, 208),
        "visual": "radar",
    },
    {
        "id": "04_pro",
        "tag": "04 · 进阶与免拆升级",
        "title": "分类管理 · 声腔调谐 · 蓝牙 OTA",
        "subtitle": "离线保留记录 · 手机蓝牙无线更新硬件固件",
        "bullets": [
            "可为每个 Tag 命名与分类收藏，离线仍保留最后电量与时间",
            "展开「声腔调谐」，微调最响共振频率匹配 3D 打印外壳",
            "后续更新硬件程序无需拆壳，选好固件包即可蓝牙无线升级",
        ],
        "narration": "你还可以点击编辑，为每台设备起名字和分类收藏，设备离线时也会保留上次电量记录。在详情页底部展开高级选项，可以微调声腔共鸣频率找到最响音色，还能免拆壳直接通过蓝牙无线升级主板固件。",
        "bg": RES_DIR / "bg_season_autumn.jpg",
        "light": False,
        "accent": (243, 209, 170),
        "visual": "ota",
    },
    {
        "id": "05_seasons_cloud",
        "tag": "05 · 四季外观 & 云端更新",
        "title": "四季动态画面 · 一键在线更新",
        "subtitle": "春落樱、冬飘雪随季节变化 · 手机端直连升级",
        "bullets": [
            "默认按当前月份切换四季画面，点右上角季节图标随时自由切换",
            "春季亮白落樱动态飘花，冬季曜石暗黑伴随灵动小雪花",
            "首页点击「检查更新」，发现新版自动弹窗，国内网络一键升级",
        ],
        "narration": "最后，软件会根据当前月份自动呈现四季液态玻璃主题：春天是亮白樱花与动态落花，冬天是曜石暗黑与飘雪效果，点击右上角季节图标可随时切换。首页点击检查更新，有新版本时手机端一键即可联网升级。祝你使用愉快！",
        "bg": RES_DIR / "bg_season_spring.jpg",
        "light": True,
        "accent": (212, 82, 133),
        "visual": "seasons",
    },
]


def load_font(size, bold=False):
    candidates = [
        r"C:\Windows\Fonts\msyhbd.ttc" if bold else r"C:\Windows\Fonts\msyh.ttc",
        r"C:\Windows\Fonts\simhei.ttf",
        r"C:\Windows\Fonts\arialbd.ttf" if bold else r"C:\Windows\Fonts\arial.ttf",
    ]
    for p in candidates:
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size)
            except Exception:
                pass
    return ImageFont.load_default()


FONT_TAG = load_font(22, bold=True)
FONT_TITLE = load_font(42, bold=True)
FONT_SUB = load_font(22, bold=False)
FONT_BULLET = load_font(21, bold=False)
FONT_CAPTION = load_font(23, bold=True)
FONT_BIG = load_font(54, bold=True)
FONT_SMALL = load_font(19, bold=False)


def mp3_to_wav_padded(mp3_path: Path, wav_path: Path, pre_s=0.35, post_s=0.55) -> float:
    raw_wav = mp3_path.with_suffix(".raw.wav")
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", str(mp3_path), "-ar", "24000", "-ac", "1", str(raw_wav)],
        check=True,
    )
    audio, sr = sf.read(str(raw_wav), dtype="float32")
    peak = float(np.max(np.abs(audio))) + 1e-6
    audio = audio * (0.90 / peak)
    full = np.concatenate([np.zeros(int(sr * pre_s), np.float32), audio, np.zeros(int(sr * post_s), np.float32)])
    sf.write(str(wav_path), full, sr)
    raw_wav.unlink(missing_ok=True)
    return len(full) / float(sr)


def synthesize_with_edge_tts():
    import edge_tts

    voice = "zh-CN-XiaoxiaoNeural"
    durations = []
    wav_paths = []

    async def gen_all():
        for sc in SCENES:
            mp3_p = AUDIO_DIR / f"{sc['id']}.mp3"
            wav_p = AUDIO_DIR / f"{sc['id']}.wav"
            if wav_p.exists() and wav_p.stat().st_size > 30_000:
                data, sr = sf.read(str(wav_p), dtype="float32")
                dur = len(data) / float(sr)
                print(f"[cached] {sc['id']}: {dur:.2f}s")
                durations.append(dur)
                wav_paths.append(wav_p)
                continue
            last_err = None
            for attempt in range(5):
                try:
                    comm = edge_tts.Communicate(sc["narration"], voice=voice, rate="+4%", pitch="+0Hz")
                    await comm.save(str(mp3_p))
                    dur = mp3_to_wav_padded(mp3_p, wav_p)
                    print(f"[edge-tts {voice}] {sc['id']}: {dur:.2f}s")
                    durations.append(dur)
                    wav_paths.append(wav_p)
                    last_err = None
                    break
                except Exception as e:
                    last_err = e
                    print(f"  retry {attempt+1} for {sc['id']}: {e}")
                    await asyncio.sleep(1.5 + attempt)
            if last_err is not None:
                raise last_err

    asyncio.run(gen_all())
    return combine_wavs(wav_paths), durations


def synthesize_with_qwen3_tts():
    import torch
    from modelscope import snapshot_download
    from qwen_tts import Qwen3TTSModel

    model_dir = snapshot_download("Qwen/Qwen3-TTS-12Hz-0.6B-CustomVoice")
    device = "cuda:0" if torch.cuda.is_available() else "cpu"
    dtype = torch.bfloat16 if torch.cuda.is_available() else torch.float32
    model = Qwen3TTSModel.from_pretrained(model_dir, device_map=device, dtype=dtype)
    durations, wav_paths = [], []
    for sc in SCENES:
        out_wav = AUDIO_DIR / f"{sc['id']}.wav"
        wavs, sr = model.generate_custom_voice(text=sc["narration"], language="Chinese", speaker="Vivian")
        audio = np.asarray(wavs[0], dtype=np.float32)
        audio = audio * (0.90 / (float(np.max(np.abs(audio))) + 1e-6))
        full = np.concatenate([np.zeros(int(sr * 0.35), np.float32), audio, np.zeros(int(sr * 0.55), np.float32)])
        sf.write(str(out_wav), full, sr)
        dur = len(full) / float(sr)
        print(f"[Qwen3-TTS] {sc['id']}: {dur:.2f}s")
        durations.append(dur)
        wav_paths.append(out_wav)
    return combine_wavs(wav_paths), durations


def combine_wavs(wav_paths):
    parts, sr_ref = [], None
    for wp in wav_paths:
        data, sr = sf.read(str(wp), dtype="float32")
        if sr_ref is None:
            sr_ref = sr
        parts.append(data)
    full = np.concatenate(parts)
    out = AUDIO_DIR / "full_narration.wav"
    sf.write(str(out), full, sr_ref)
    print(f"Combined voiceover: {len(full)/sr_ref:.2f}s @ {sr_ref}Hz -> {out}")
    return out


def wrap_text(draw, text, font, max_w):
    lines, cur = [], ""
    for ch in text:
        test = cur + ch
        bbox = draw.textbbox((0, 0), test, font=font)
        if bbox[2] - bbox[0] > max_w and cur:
            lines.append(cur)
            cur = ch
        else:
            cur = test
    if cur:
        lines.append(cur)
    return lines


def draw_glass_rect(base_rgba, box, radius, light_mode, accent, alpha_override=None):
    x0, y0, x1, y1 = [int(v) for v in box]
    overlay = Image.new("RGBA", base_rgba.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(overlay)
    if light_mode:
        fill = (255, 255, 255, alpha_override or 196)
        border = (255, 255, 255, 245)
        edge = (accent[0], accent[1], accent[2], 95)
    else:
        fill = (16, 19, 27, alpha_override or 178)
        border = (255, 255, 255, 118)
        edge = (accent[0], accent[1], accent[2], 82)
    d.rounded_rectangle((x0, y0, x1, y1), radius=radius, fill=fill, outline=border, width=2)
    d.rounded_rectangle((x0 + 2, y0 + 2, x1 - 2, y1 - 2), radius=max(radius - 2, 4), outline=edge, width=1)
    return Image.alpha_composite(base_rgba, overlay)


def draw_visual_widget(img_rgba, sc, t_norm):
    cx, cy = W // 2, 540
    light = sc["light"]
    acc = sc["accent"]
    ink = (22, 20, 28, 255) if light else (250, 251, 255, 255)
    sub = (90, 84, 98, 255) if light else (206, 212, 224, 255)

    img_rgba = draw_glass_rect(img_rgba, (68, 345, W - 68, 735), 38, light, acc)
    d = ImageDraw.Draw(img_rgba)
    vis = sc["visual"]
    pulse = 0.5 + 0.5 * math.sin(t_norm * math.pi * 6.0)

    if vis == "intro":
        r_ring = 95 + int((t_norm * 3.0 % 1.0) * 112)
        a_ring = int((1.0 - (t_norm * 3.0 % 1.0)) * 185)
        d.ellipse((cx - r_ring, cy - r_ring, cx + r_ring, cy + r_ring), outline=(220, 232, 255, a_ring), width=3)
        side = 186
        x0, y0 = cx - side // 2, cy - side // 2
        d.rounded_rectangle((x0, y0 + 8, x0 + side, y0 + side + 8), radius=52, fill=(0, 0, 0, 100))
        d.rounded_rectangle((x0, y0, x0 + side, y0 + side), radius=52, fill=(224, 233, 246, 255), outline=(255, 255, 255, 255), width=3)
        d.text((cx, cy - 16), "H", fill=(62, 74, 96, 255), font=FONT_BIG, anchor="mm")
        d.ellipse((cx - 9, cy + 44, cx + 9, cy + 62), fill=(20, 22, 28, 255), outline=(180, 188, 200, 255), width=2)
        d.text((cx, 692), "33.2 × 33.2 × 9.0 mm  ·  BLE 5.4", fill=sub, font=FONT_SMALL, anchor="mm")

    elif vis == "battery":
        d.ellipse((cx - 86, cy - 108, cx + 86, cy + 64), fill=(225, 242, 252, 255), outline=(116, 158, 188, 255), width=4)
        d.text((cx, cy - 34), "CR2032", fill=(32, 54, 74, 255), font=FONT_CAPTION, anchor="mm")
        d.text((cx, cy + 6), "+ 3.0V", fill=(26, 132, 184, 255), font=FONT_SMALL, anchor="mm")
        pct = int(78 + 14 * pulse)
        bar_w = int(380 * (pct / 100.0))
        d.rounded_rectangle((cx - 190, 628, cx + 190, 650), radius=11, fill=(180, 205, 222, 120))
        d.rounded_rectangle((cx - 190, 628, cx - 190 + bar_w, 650), radius=11, fill=(22, 155, 114, 255))
        d.text((cx, 688), f"剩余电量 {pct}%  ·  2965 mV  ·  免连接直显", fill=ink, font=FONT_SMALL, anchor="mm")

    elif vis == "radar":
        dist_m = max(0.4, 3.6 - 3.2 * min(1.0, t_norm * 1.15))
        rssi = int(-76 + 28 * min(1.0, t_norm * 1.15))
        ring_col = (255, 178, 168) if dist_m < 0.8 else ((255, 216, 159) if dist_m < 1.8 else (173, 240, 208))
        for frac in (0.98, 0.76, 0.54):
            r = int(152 * frac)
            d.ellipse((cx - r, cy - r, cx + r, cy + r), outline=(ring_col[0], ring_col[1], ring_col[2], 120), width=2)
        wave_r = int(78 + ((t_norm * 4.0) % 1.0) * 86)
        wave_a = int((1.0 - ((t_norm * 4.0) % 1.0)) * 210)
        d.ellipse((cx - wave_r, cy - wave_r, cx + wave_r, cy + wave_r), outline=(ring_col[0], ring_col[1], ring_col[2], wave_a), width=4)
        d.ellipse((cx - 92, cy - 92, cx + 92, cy + 92), fill=(18, 22, 30, 230), outline=(255, 255, 255, 190), width=3)
        d.text((cx, cy - 12), f"{dist_m:.1f} m", fill=(255, 255, 255, 255), font=FONT_BIG, anchor="mm")
        d.text((cx, cy + 38), f"{rssi} dBm", fill=(ring_col[0], ring_col[1], ring_col[2], 255), font=FONT_SMALL, anchor="mm")
        d.text((cx, 704), "越近滴声越急促 · 手机同步触觉震动", fill=sub, font=FONT_SMALL, anchor="mm")

    elif vis == "ota":
        hz = int(3800 + 450 * pulse)
        prog = min(1.0, t_norm * 1.12)
        d.text((cx, 415), f"声腔谐振微调 · {hz} Hz", fill=ink, font=FONT_CAPTION, anchor="mm")
        d.rounded_rectangle((cx - 210, 452, cx + 210, 470), radius=9, fill=(255, 255, 255, 55))
        knob_x = int(cx - 210 + 420 * ((hz - 3500) / 1000.0))
        d.rounded_rectangle((cx - 210, 452, knob_x, 470), radius=9, fill=(243, 209, 170, 235))
        d.ellipse((knob_x - 16, 445, knob_x + 16, 477), fill=(255, 255, 255, 255))

        d.text((cx, 545), f"蓝牙无线烧录 (BLE OTA) · {int(prog * 100)}%", fill=ink, font=FONT_CAPTION, anchor="mm")
        d.rounded_rectangle((cx - 210, 582, cx + 210, 604), radius=11, fill=(255, 255, 255, 55))
        d.rounded_rectangle((cx - 210, 582, cx - 210 + int(420 * prog), 604), radius=11, fill=(173, 240, 208, 240))
        d.text((cx, 668), "双区备份防变砖 · 免拆外壳蓝牙更新硬件固件", fill=sub, font=FONT_SMALL, anchor="mm")

    elif vis == "seasons":
        seasons_info = [
            ("春 · 亮白落樱", (245, 168, 202)),
            ("夏 · 晴白微光", (130, 208, 242)),
            ("秋 · 暗夜落枫", (232, 168, 108)),
            ("冬 · 曜石飘雪", (170, 188, 224)),
        ]
        active_idx = int((t_norm * 4.0) % 4)
        for idx, (lbl, col) in enumerate(seasons_info):
            col_i, row_i = idx % 2, idx // 2
            bx0, by0 = 108 + col_i * 256, 398 + row_i * 104
            is_act = idx == active_idx
            d.rounded_rectangle(
                (bx0, by0, bx0 + 238, by0 + 82),
                radius=24,
                fill=(col[0], col[1], col[2], 135 if is_act else 55),
                outline=(col[0], col[1], col[2], 245 if is_act else 110),
                width=3 if is_act else 1,
            )
            d.text((bx0 + 119, by0 + 41), lbl, fill=ink, font=FONT_BULLET, anchor="mm")

        d.rounded_rectangle((cx - 205, 622, cx + 205, 692), radius=35, fill=(212, 82, 133, 215), outline=(255, 255, 255, 235), width=2)
        d.text((cx, 657), "检查更新 · 发现新版手机一键升级", fill=(255, 255, 255, 255), font=FONT_CAPTION, anchor="mm")

    return img_rgba


def render_video(full_wav, durations):
    bgs = {}
    for sc in SCENES:
        im = Image.open(sc["bg"]).convert("RGB").resize((W, H), Image.Resampling.LANCZOS)
        im = im.filter(ImageFilter.GaussianBlur(radius=2.2))
        bgs[sc["id"]] = im.convert("RGBA")

    ffmpeg_cmd = [
        "ffmpeg", "-y", "-loglevel", "warning",
        "-f", "rawvideo", "-vcodec", "rawvideo", "-pix_fmt", "rgb24",
        "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
        "-i", str(full_wav),
        "-c:v", "libx264", "-preset", "medium", "-crf", "24",
        "-pix_fmt", "yuv420p", "-profile:v", "main", "-movflags", "+faststart",
        "-c:a", "aac", "-b:a", "128k", "-ar", "44100",
        "-shortest", str(OUT_VIDEO),
    ]
    proc = subprocess.Popen(ffmpeg_cmd, stdin=subprocess.PIPE)

    rng = np.random.default_rng(42)
    p_x = rng.uniform(0, W, 24)
    p_y = rng.uniform(0, H, 24)
    p_spd = rng.uniform(0.7, 1.5, 24)
    p_sz = rng.uniform(5, 11, 24)

    total_frames = 0
    for sc_idx, (sc, dur) in enumerate(zip(SCENES, durations)):
        n_frames = max(1, int(round(dur * FPS)))
        base_bg = bgs[sc["id"]]
        light = sc["light"]
        acc = sc["accent"]
        ink = (20, 18, 26, 255) if light else (250, 251, 255, 255)
        sub_col = (84, 78, 94, 255) if light else (206, 212, 224, 255)

        for f in range(n_frames):
            t = f / float(max(1, n_frames - 1))
            frame = base_bg.copy()
            d = ImageDraw.Draw(frame)

            for k in range(24):
                yy = int((p_y[k] + (total_frames * 2.2 * p_spd[k])) % H)
                xx = int((p_x[k] + math.sin(total_frames * 0.04 + k) * 24) % W)
                r = int(p_sz[k])
                if sc["id"] == "05_seasons_cloud":
                    d.ellipse((xx - r, yy - int(r * 0.65), xx + r, yy + int(r * 0.65)), fill=(246, 146, 188, 160))
                elif not light:
                    d.ellipse((xx - r // 2, yy - r // 2, xx + r // 2, yy + r // 2), fill=(240, 246, 255, 120))
                else:
                    d.ellipse((xx - r // 2, yy - r // 2, xx + r // 2, yy + r // 2), fill=(150, 215, 245, 115))

            frame = draw_glass_rect(frame, (44, 58, 264, 116), 29, light, acc)
            frame = draw_glass_rect(frame, (W - 266, 58, W - 44, 116), 29, light, acc)
            d = ImageDraw.Draw(frame)
            d.text((154, 87), "H  Huang-Tag", fill=ink, font=FONT_TAG, anchor="mm")
            d.text((W - 155, 87), sc["tag"], fill=(acc[0], acc[1], acc[2], 255), font=FONT_TAG, anchor="mm")

            d.text((W // 2, 206), sc["title"], fill=ink, font=FONT_TITLE, anchor="mm")
            d.text((W // 2, 266), sc["subtitle"], fill=sub_col, font=FONT_SUB, anchor="mm")

            frame = draw_visual_widget(frame, sc, t)

            frame = draw_glass_rect(frame, (48, 780, W - 48, 1020), 34, light, acc)
            d = ImageDraw.Draw(frame)
            by = 824
            for b_idx, bullet in enumerate(sc["bullets"]):
                active_b = (t >= b_idx * 0.28)
                d.ellipse((78, by - 6, 92, by + 8), fill=(acc[0], acc[1], acc[2], 255 if active_b else 120))
                d.text((108, by - 14), bullet, fill=ink if active_b else sub_col, font=FONT_BULLET)
                by += 68

            frame = draw_glass_rect(frame, (44, 1060, W - 44, 1196), 26, light, acc, alpha_override=212 if light else 196)
            d = ImageDraw.Draw(frame)
            chunks = [c for c in sc["narration"].replace("。", "。|").replace("：", "：|").split("|") if c.strip()]
            c_idx = min(len(chunks) - 1, int(t * len(chunks)))
            lines = wrap_text(d, chunks[c_idx].strip(), FONT_CAPTION, W - 136)
            ly = 1128 - (len(lines) - 1) * 18
            for line in lines[:3]:
                d.text((W // 2, ly), line, fill=ink, font=FONT_CAPTION, anchor="mm")
                ly += 34

            overall = (sc_idx + t) / float(len(SCENES))
            d.rounded_rectangle((64, 1228, W - 64, 1236), radius=4, fill=(140, 148, 165, 90))
            d.rounded_rectangle((64, 1228, 64 + int((W - 128) * overall), 1236), radius=4, fill=(acc[0], acc[1], acc[2], 240))

            fade = 1.0
            if f < 8:
                fade = f / 8.0
            elif f > n_frames - 8:
                fade = (n_frames - 1 - f) / 8.0
            rgb = np.asarray(frame.convert("RGB"), dtype=np.uint8)
            if fade < 0.99:
                bg_val = 248 if light else 6
                rgb = (rgb.astype(np.float32) * fade + bg_val * (1.0 - fade)).astype(np.uint8)

            proc.stdin.write(rgb.tobytes())
            total_frames += 1

            if f == n_frames // 2:
                frame.convert("RGB").resize((360, 640), Image.Resampling.LANCZOS).save(SCRATCH / f"video_keyframe_{sc['id']}.png")

    proc.stdin.close()
    ret = proc.wait()
    if ret != 0:
        raise RuntimeError(f"ffmpeg failed with exit code {ret}")
    print(f"VIDEO_READY: {OUT_VIDEO} ({OUT_VIDEO.stat().st_size} bytes, {total_frames} frames, {total_frames/FPS:.1f}s)")


if __name__ == "__main__":
    engine = "qwen3" if "--qwen3" in sys.argv else "edge"
    wav_path, scene_durs = synthesize_with_qwen3_tts() if engine == "qwen3" else synthesize_with_edge_tts()
    render_video(wav_path, scene_durs)
