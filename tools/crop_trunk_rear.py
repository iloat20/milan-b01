from PIL import Image
for s in ("open", "closed"):
    im = Image.open(f"docs/shots/icons/3d-crops/trunk_su7_rear_{s}.png")
    c = im.crop((185, 95, 505, 415)).resize((512, 512), Image.LANCZOS)
    c.save(f"docs/shots/icons/3d-crops/trunk_rear_zoom_{s}.png")

a = Image.open("docs/shots/icons/3d-crops/trunk_rear_zoom_closed.png").resize((300, 300), Image.LANCZOS)
b = Image.open("docs/shots/icons/3d-crops/trunk_rear_zoom_open.png").resize((300, 300), Image.LANCZOS)
board = Image.new("RGBA", (680, 380), (0, 0, 0, 255))
board.paste(a, (20, 30), a)
board.paste(b, (360, 30), b)
board.save("docs/shots/icons/27-trunk-rear-zoom.png")
print("ok")
