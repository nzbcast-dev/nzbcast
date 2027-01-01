"""The window people see when they open the installer: the app, an arrow, and the Applications folder.

Read by dmgbuild, which passes in `defines`. Positions and sizes are in points, from the window's top left corner.
Settings are listed at https://dmgbuild.readthedocs.io/en/latest/settings.html
"""

import os.path

app = defines["app"]
app_name = os.path.basename(app)

files = [app]
symlinks = {"Applications": "/Applications"}
icon = defines["icon"]

background = "builtin-arrow"
default_view = "icon-view"
window_position = (200, 200)
window_size = (640, 280)
window_rect = (window_position, window_size)

icon_size = 128
icon_locations = {
    app_name: (140, 120),
    "Applications": (500, 120),
}
