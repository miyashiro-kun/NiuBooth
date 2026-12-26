import io, os, subprocess, sys, threading, time, winsound, tkinter as tk
from tkinter import filedialog
from urllib.parse import urlencode
from urllib.request import urlopen
import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageOps, ImageTk

OUT = os.path.join(os.path.expanduser("~"), "Pictures", "PhotoBooth")
RAW = os.path.join(OUT, "raw")
os.makedirs(RAW, exist_ok=True)
DCC = "http://localhost:5513/"
BG, BLUE, FG = "#F5FCFF", "#007DA8", "white"
SIZES = [("Strip 3", 5, 15, 1, 3), ("Strip 4", 6, 18, 1, 4), ("Polaroid", 7.5, 9, 1, 1),
         ("Grid 4", 10, 15, 2, 2), ("Grid 6", 10, 15, 2, 3), ("Landscape", 15, 10, 1, 1)]
STICKERS = ["🎀", "👑", "⭐", "💙", "☄️", "✨", "🎉", "🐱"]

def resource(n):
    return os.path.join(getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__))), n)

def icon(px=256):
    im = Image.new("RGBA", (256, 256))
    d = ImageDraw.Draw(im)
    d.rounded_rectangle((0, 0, 255, 255), 60, fill="#5FD3F3")
    d.rounded_rectangle((45, 80, 211, 196), 18, fill="white")
    d.rectangle((90, 60, 166, 84), fill="white")
    d.ellipse((93, 100, 163, 170), fill=BLUE)
    return im.resize((max(1, px),) * 2)

def dcc(**q):
    return urlopen(DCC + "?" + urlencode(q), timeout=20).read()

def slots(s, d):
    _, w, h, c, r = s
    m = w * .05
    sw, sh = (w - m * (c + 1)) / c, (h * .9 - m * (r + 1)) / r
    return [tuple(int(v * d) for v in (x, y, x + sw, y + sh))
            for j in range(r) for i in range(c)
            for x, y in [(m + i * (sw + m), m + j * (sh + m))]]

def emoji(t, px):
    im = Image.new("RGBA", (int(px * 1.4),) * 2)
    f = ImageFont.truetype("seguiemj.ttf", px)
    ImageDraw.Draw(im).text((im.width / 2, im.height / 2), t, font=f, anchor="mm", embedded_color=True)
    return im

def render(s, photos, stickers, d):
    im = Image.new("RGB", (int(s[1] * d), int(s[2] * d)), "#5FD3F3")
    for i, b in enumerate(slots(s, d)):
        size = (b[2] - b[0], b[3] - b[1])
        im.paste(ImageOps.fit(photos[i], size) if photos[i] else Image.new("RGB", size, "white"), b[:2])
    ImageDraw.Draw(im).text((im.width / 2, s[2] * d * .95), "Photo Booth", fill="white", anchor="mm",
                            font=ImageFont.truetype("arialbd.ttf", max(8, int(s[2] * d * .04))))
    for t, x, y, k in stickers:
        e = emoji(t, max(8, int(s[1] * d * k)))
        im.paste(e, (int(x * d - e.width / 2), int(y * d - e.height / 2)), e)
    return im

class App(tk.Tk):
    def __init__(self):
        super().__init__()
        self.title("Photo Booth")
        self.geometry("1100x760")
        self.configure(bg=BG)
        self.frame_now, self.stop, self.busy = None, None, False
        self.shots, self.retake = [], None
        self.palm, self.recognizer, self.dir = False, None, 1
        if os.path.exists(resource("icon.ico")):
            self.iconbitmap(resource("icon.ico"))
        self.menu()
        self.splash()

    def splash(self):
        self.withdraw()
        top = tk.Toplevel(self)
        top.overrideredirect(True)
        top.geometry(f"300x300+{self.winfo_screenwidth() // 2 - 150}+{self.winfo_screenheight() // 2 - 150}")
        label = tk.Label(top, bg="#5FD3F3")
        label.pack(fill="both", expand=True)
        def step(i=0):
            if i > 30:
                top.destroy()
                return self.deiconify()
            t = min(1, i / 22) - 1
            scale = 1 + 2.7 * t ** 3 + 1.7 * t ** 2
            label.img = ImageTk.PhotoImage(icon(int(60 + 140 * scale)))
            label.config(image=label.img)
            self.after(30, step, i + 1)
        step()

    def toast(self, msg):
        t = tk.Label(self.body, text=msg, bg=BLUE, fg=FG, font=("Segoe UI", 11), padx=18, pady=8)
        t.place(relx=.5, rely=1, y=-80, anchor="s")
        self.after(2000, lambda: t.winfo_exists() and t.destroy())

    def back(self, cmd):
        self.dir = -1
        cmd()

    def page(self, title, back=None):
        if self.stop:
            self.stop.set()
            self.stop = None
        for w in self.winfo_children():
            w.destroy()
        self.keep, self.busy = [], False
        self.unbind("<space>")
        self.body = body = tk.Frame(self.body, bg=BG)
        def slide(x):
            if body.winfo_exists():
                body.place(relx=x, rely=0, relwidth=1, relheight=1)
                if abs(x) > .002:
                    self.after(16, slide, x * .72)
        slide(.12 * self.dir)
        self.dir = 1
        tk.Label(body, text=title, font=("Segoe UI", 22, "bold"), bg=BG, fg=BLUE).pack(pady=8)
        if back:
            self.button(body, "◀ Kembali", lambda: self.back(back)).place(x=10, y=10)

    def button(self, parent, text, cmd):
        return tk.Button(parent, text=text, command=cmd, bg=BLUE, fg=FG, relief="flat",
                         font=("Segoe UI", 12), padx=16, pady=6)

    def photo(self, im, box):
        im = im.copy()
        im.thumbnail(box)
        p = ImageTk.PhotoImage(im)
        self.keep.append(p)
        return p

    def menu(self):
        self.page("Photo Booth")
        for text, cmd in [("📷 DSLR (digiCamControl)", lambda: self.start(True)),
                          ("🎥 Webcam / Webcam Utility", lambda: self.start(False)),
                          ("🖼 Gallery", self.gallery)]:
            self.button(self.body, text, cmd).pack(pady=10, ipadx=30)

    def start(self, dslr):
        self.dslr, self.shots, self.retake = dslr, [], None
        self.camera()

    def feed(self, stop):
        cap = None
        try:
            if self.dslr:
                dcc(slc="set", param1="session.folder", param2=RAW)
                dcc(CMD="LiveViewWnd_Show")
            else:
                cap = cv2.VideoCapture(0, cv2.CAP_DSHOW)
                cap.set(cv2.CAP_PROP_FRAME_WIDTH, 1920)
                cap.set(cv2.CAP_PROP_FRAME_HEIGHT, 1080)
        except OSError:
            pass
        try:
            if not self.recognizer:
                import mediapipe as mp
                from mediapipe.tasks.python import BaseOptions, vision
                with open(resource("gesture_recognizer.task"), "rb") as f:
                    options = vision.GestureRecognizerOptions(base_options=BaseOptions(model_asset_buffer=f.read()))
                reader = vision.GestureRecognizer.create_from_options(options)
                self.recognizer = lambda im: reader.recognize(mp.Image(image_format=mp.ImageFormat.SRGB, data=np.asarray(im)))
        except Exception as e:
            print("Gesture tidak aktif:", e)
        last, hits = 0, 0
        while not stop.is_set():
            if self.recognizer and self.frame_now and not self.busy and time.time() - last > .3:
                last = time.time()
                found = any(g[0].category_name == "Open_Palm" for g in self.recognizer(self.frame_now).gestures)
                hits = hits + 1 if found else 0
                if hits >= 2:
                    hits, self.palm = 0, True
            try:
                if cap:
                    ok, f = cap.read()
                    if ok:
                        self.frame_now = Image.fromarray(cv2.cvtColor(f, cv2.COLOR_BGR2RGB))
                else:
                    data = urlopen(DCC + "liveview.jpg", timeout=3).read()
                    self.frame_now = Image.open(io.BytesIO(data)).convert("RGB")
            except OSError:
                time.sleep(.5)
            time.sleep(.04)
        if cap:
            cap.release()

    def camera(self):
        self.page("Ambil foto", self.menu)
        self.frame_now, self.palm = None, False
        self.stop = stop = threading.Event()
        bar = tk.Frame(self.body, bg="#E3F6FD", padx=12, pady=8)
        bar.pack(side="bottom", pady=10)
        self.button(bar, "◀", lambda: self.back(self.menu)).pack(side="left", padx=8)
        self.button(bar, "⬤ Jepret", self.countdown).pack(side="left", padx=8)
        self.button(bar, "Next ▶", lambda: self.sizes() if self.shots else self.toast("Ambil foto dulu")).pack(side="left", padx=8)
        self.view = view = tk.Canvas(self.body, width=850, height=540, bg="black", highlightthickness=0)
        view.pack(expand=True)
        live = view.create_image(425, 270)
        self.count = view.create_text(425, 270, fill="white", font=("Segoe UI", 96, "bold"))
        self.bind("<space>", lambda e: self.countdown())
        self.thumbs()
        self.toast("Tekan ⬤ / Spasi, atau tunjukkan telapak tangan ✋")
        threading.Thread(target=self.feed, args=(stop,), daemon=True).start()

        def tick():
            if stop.is_set():
                return
            if self.frame_now:
                im = ImageOps.mirror(self.frame_now)
                im.thumbnail((850, 540))
                view.img = ImageTk.PhotoImage(im)
                view.itemconfig(live, image=view.img)
            if self.palm:
                self.palm = False
                self.countdown()
            self.after(60, tick)
        tick()

    def fly(self, stop, index):
        view = self.view
        flash = view.create_rectangle(0, 0, 850, 540, fill="white")
        self.after(120, lambda: stop.is_set() or view.delete(flash))
        threading.Thread(target=winsound.Beep, args=(1800, 60), daemon=True).start()
        card = self.shots[index].copy()
        card.thumbnail((320, 320))
        card = ImageOps.expand(card, (14, 14, 14, 50), "white").convert("RGBA")
        item = view.create_image(425, 270)
        def step(i=0):
            if stop.is_set():
                return
            t = max(0, i - 25) / 30
            e = 1 - (1 - t) ** 3
            k = 1 - .75 * e
            im = card.resize((int(card.width * k), int(card.height * k))).rotate(7 * (1 - e), expand=True)
            view.img2 = ImageTk.PhotoImage(im)
            view.itemconfig(item, image=view.img2)
            view.coords(item, 425 + 375 * e, 270 + (55 + index * 85 - 270) * e)
            if i < 55:
                self.after(16, step, i + 1)
            else:
                view.delete(item)
                self.busy = False
                self.thumbs()
        step()

    def countdown(self, n=3):
        if n == 3:
            if self.busy:
                return
            self.busy = True
        stop = self.stop
        if not stop or stop.is_set():
            return
        if n:
            self.view.itemconfig(self.count, text=str(n))
            self.after(1000, lambda: stop.is_set() or self.countdown(n - 1))
        else:
            self.view.itemconfig(self.count, text="")
            threading.Thread(target=self.capture, args=(stop,), daemon=True).start()

    def capture(self, stop):
        try:
            if self.dslr:
                before = set(os.listdir(RAW))
                dcc(slc="capture", param1="", param2="")
                for _ in range(100):
                    time.sleep(.2)
                    new = [f for f in set(os.listdir(RAW)) - before if f.lower().endswith((".jpg", ".jpeg"))]
                    if new:
                        break
                else:
                    raise OSError("Foto tidak diterima dari kamera")
                time.sleep(.8)
                im = Image.open(os.path.join(RAW, new[0]))
                im.load()
                dcc(CMD="LiveViewWnd_Show")
            else:
                if not self.frame_now:
                    raise OSError("Kamera belum siap")
                im = ImageOps.mirror(self.frame_now)
            im = ImageOps.exif_transpose(im).convert("RGB")
            im.thumbnail((2400, 2400))
            self.after(0, self.got, stop, im)
        except OSError as e:
            self.after(0, self.failed, stop, str(e))

    def failed(self, stop, msg):
        if not stop.is_set():
            self.busy = False
            self.toast(msg)

    def got(self, stop, im):
        if stop.is_set():
            return
        index = len(self.shots) if self.retake is None else self.retake
        self.shots[index:index + 1] = [im]
        self.retake = None
        self.fly(stop, index)

    def thumbs(self):
        self.view.delete("thumb")
        for i, im in enumerate(self.shots):
            tag = f"t{i}"
            self.view.create_image(800, 55 + i * 85, image=self.photo(ImageOps.expand(ImageOps.fit(im, (80, 70)), 4, "white"), (90, 80)), tags=("thumb", tag))
            self.view.tag_bind(tag, "<Button-1>", lambda e, i=i: self.preview(i))

    def preview(self, i):
        top = tk.Toplevel(self)
        tk.Label(top, image=self.photo(self.shots[i], (700, 500))).pack()
        def delete():
            self.shots.pop(i)
            self.retake = None
            top.destroy()
            self.thumbs()
        def again():
            self.retake = i
            top.destroy()
        self.button(top, "Retake", again).pack(side="left", padx=20, pady=8)
        self.button(top, "Hapus", delete).pack(side="right", padx=20, pady=8)
        top.grab_set()

    def sizes(self):
        self.page("Pilih ukuran", self.camera)
        pick, cards = [0], []
        def mark(i):
            pick[0] = i
            for j, c in enumerate(cards):
                c.config(bg=BLUE if j == i else "#E3F6FD")
        self.button(self.body, "Next ▶", lambda: self.new_editor(SIZES[pick[0]])).pack(side="bottom", pady=8)
        grid = tk.Frame(self.body, bg=BG)
        grid.pack(expand=True)
        cols = [tk.Frame(grid, bg=BG) for _ in range(3)]
        heights = [0, 0, 0]
        for c in cols:
            c.pack(side="left", anchor="n", padx=6)
        for i, s in enumerate(SIZES):
            n = heights.index(min(heights))
            h = int(150 * s[2] / s[1])
            h = min(h, 240)
            heights[n] += h + 40
            card = tk.Button(cols[n], text=f"{s[0]} ({s[1]}x{s[2]} cm)", compound="top", relief="flat", padx=8, pady=8,
                             image=self.photo(render(s, [None] * (s[3] * s[4]), [], 40), (150, h)), command=lambda i=i: mark(i))
            card.pack(pady=5)
            cards.append(card)
        mark(0)

    def new_editor(self, s):
        self.size, self.slots, self.stickers = s, [None] * (s[3] * s[4]), []
        self.editor()

    def editor(self, deco=False):
        self.page("Hias fotomu" if deco else "Susun fotomu", (lambda: self.editor()) if deco else self.sizes)
        s = self.size
        d = min(850 / s[1], 470 / s[2])
        def forward():
            if not all(self.slots):
                return self.toast("Isi semua kotak dulu")
            self.finish() if deco else self.editor(True)
        self.button(self.body, "Next ▶", forward).pack(side="bottom", pady=6)
        tray = tk.Frame(self.body, bg="#E3F6FD")
        tray.pack(side="bottom")
        canvas = tk.Canvas(self.body, width=int(s[1] * d), height=int(s[2] * d), highlightthickness=0)
        canvas.pack(expand=True)
        state = {}

        def draw():
            canvas.img = ImageTk.PhotoImage(render(s, self.slots, self.stickers, d))
            canvas.create_image(0, 0, image=canvas.img, anchor="nw")

        def slot_at(x, y):
            return next((i for i, b in enumerate(slots(s, d)) if b[0] <= x <= b[2] and b[1] <= y <= b[3]), None)

        def sticker_at(x, y):
            return next((i for i in reversed(range(len(self.stickers)))
                         if abs(self.stickers[i][1] * d - x) < 35 and abs(self.stickers[i][2] * d - y) < 35), None)

        def drop(e, item):
            x, y = e.x_root - canvas.winfo_rootx(), e.y_root - canvas.winfo_rooty()
            if not (0 <= x < s[1] * d and 0 <= y < s[2] * d):
                return
            if deco:
                self.stickers.append((item, x / d, y / d, .18))
            elif slot_at(x, y) is not None:
                self.slots[slot_at(x, y)] = item
            draw()

        for item in STICKERS if deco else self.shots:
            label = tk.Label(tray, bg="#E3F6FD", cursor="hand2", image=self.photo(emoji(item, 32) if deco else item, (90, 70)))
            label.pack(side="left", padx=3, pady=4)
            label.bind("<ButtonRelease-1>", lambda e, item=item: drop(e, item))

        def menu(e):
            state["held"] = True
            i, j = sticker_at(e.x, e.y), slot_at(e.x, e.y)
            def delete():
                if i is not None:
                    self.stickers.pop(i)
                else:
                    self.slots[j] = None
                draw()
            if i is not None or (j is not None and self.slots[j]):
                m = tk.Menu(self, tearoff=0)
                m.add_command(label="🗑 Hapus", command=delete)
                m.tk_popup(e.x_root, e.y_root)

        def cancel():
            self.after_cancel(state["timer"])

        def press(e):
            state.update(x=e.x, y=e.y, held=False, moved=False, i=sticker_at(e.x, e.y), timer=self.after(220, menu, e))

        def move(e):
            if abs(e.x - state["x"]) + abs(e.y - state["y"]) > 6:
                state["moved"] = True
                cancel()
            i = state["i"]
            if state["moved"] and not state["held"] and i is not None:
                t, _, _, k = self.stickers[i]
                self.stickers[i] = (t, e.x / d, e.y / d, k)
                draw()

        def release(e):
            cancel()
            i = state["i"]
            if i is not None and not state["moved"] and not state["held"]:
                t, x, y, k = self.stickers[i]
                self.stickers[i] = (t, x, y, .1 if k > .5 else k * 1.3)
                draw()

        canvas.bind("<ButtonPress-1>", press)
        canvas.bind("<B1-Motion>", move)
        canvas.bind("<ButtonRelease-1>", release)
        canvas.bind("<Button-3>", menu)
        draw()

    def finish(self):
        path = os.path.join(OUT, f"booth_{int(time.time())}.jpg")
        render(self.size, self.slots, self.stickers, 118).save(path, quality=95, dpi=(300, 300))
        self.result(path, lambda: self.editor(True))

    def gallery(self):
        self.page("Gallery", self.menu)
        area = tk.Text(self.body, bg=BG, relief="flat", cursor="arrow")
        area.pack(fill="both", expand=True, padx=20, pady=10)
        for name in sorted(os.listdir(OUT), reverse=True):
            if name.lower().endswith(".jpg"):
                path = os.path.join(OUT, name)
                b = tk.Button(area, image=self.photo(Image.open(path), (180, 220)), relief="flat",
                              command=lambda p=path: self.result(p, self.gallery))
                area.window_create("end", window=b, padx=6, pady=6)
        area.config(state="disabled")

    def result(self, path, back):
        im = Image.open(path)
        im.load()
        self.page("Hasil", back)
        def save_as():
            to = filedialog.asksaveasfilename(defaultextension=".jpg", filetypes=[("JPEG", "*.jpg")])
            if to:
                im.save(to, quality=95, dpi=(300, 300))
                self.toast("Tersimpan")
        def share():
            subprocess.run(["powershell", "-NoProfile", "-Command", "Set-Clipboard -LiteralPath $env:PB_FILE"],
                           env={**os.environ, "PB_FILE": path}, creationflags=subprocess.CREATE_NO_WINDOW)
            self.toast("Disalin. Tempel (Ctrl+V) di WhatsApp, email, dll.")
        bar = tk.Frame(self.body, bg=BG)
        bar.pack(side="bottom", pady=10)
        for text, cmd in [("Print (WiFi / USB)", lambda: os.startfile(path, "print")), ("Save As", save_as),
                          ("Share", share), ("Menu utama", self.menu)]:
            self.button(bar, text, cmd).pack(side="left", padx=8)
        tk.Label(self.body, image=self.photo(im, (900, 540)), bg=BG).pack(expand=True)

if __name__ == "__main__":
    App().mainloop()
