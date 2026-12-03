"""Compatibility entry point for the line-icon generator.

The canonical artwork lives in ``scripts/generate_ui_icons.py``; this wrapper
keeps existing local commands from regenerating the old filled icons.
"""

import sys

sys.dont_write_bytecode = True

from generate_ui_icons import main


if __name__ == "__main__":
    main()
