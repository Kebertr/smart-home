"""Local Tuya Wi-Fi adapter for RGB bulbs with data points 20-24."""
import colorsys
import json
import os
import sys


def changes(command, state):
    action, *args = command.split("/")
    if action == "power":
        return {20: args[0] == "on"}
    values = list(map(int, args))
    if action == "rgb":
        h, s, v = colorsys.rgb_to_hsv(*(x / 255 for x in values))
        if v == 0:
            return {20: False}
        color = f"{round(h * 360) % 360:04x}{round(s * 1000):04x}{max(10, round(v * 1000)):04x}"
        return {20: True, 21: "colour", 24: color}

    level = values[0] * 10
    if action == "brightness" and level == 0:
        return {20: False}
    if state["21"] != "colour":
        if action == "saturation":
            sys.exit(2)
        return {20: True, 21: "white", 22: level}

    color = state["24"]
    if len(color) != 12:
        raise ValueError("Unsupported color format")
    if action == "saturation":
        color = color[:4] + f"{level:04x}" + color[8:]
    else:
        color = color[:8] + f"{level:04x}"
    return {20: True, 24: color}


def main(lamp, command):
    import tinytuya
    prefix = f"LAMP_{lamp}_"
    device = tinytuya.Device(os.environ[prefix + "ID"], os.environ[prefix + "IP"],
                             os.environ[prefix + "KEY"], version=float(os.environ[prefix + "VERSION"]))
    device.set_socketPersistent(True)
    try:
        state = device.status()["dps"]
        if not {"20", "21", "22", "24"}.issubset(state):
            raise ValueError("Unsupported bulb")
        if command == "status":
            hue, saturation, level = 0, 0, state["22"]
            if state["21"] == "colour":
                color = state["24"]
                hue, saturation, level = (int(color[i:i+4], 16) for i in (0, 4, 8))
            print(json.dumps({"lamp": int(lamp), "on": state["20"],
                              "brightness": round(level / 10), "hue": hue,
                              "saturation": saturation / 10}))
            return
        result = device.set_multiple_values(changes(command, state))
        if isinstance(result, dict) and "Error" in result:
            raise RuntimeError("Command failed")
    finally:
        device.close()


if __name__ == "__main__":
    try:
        main(*sys.argv[1:])
    except Exception as error:
        sys.exit(f"Lamp adapter failed ({type(error).__name__})")
