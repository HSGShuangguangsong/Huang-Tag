"""Run with KiCad 8's bundled Python, not the Python used by the generator."""
from pathlib import Path
import sys
import pcbnew

board_path = str(Path(sys.argv[1]).resolve())
board = pcbnew.LoadBoard(board_path)
board.BuildConnectivity()
filler = pcbnew.ZONE_FILLER(board)
filler.Fill(board.Zones())
board.BuildConnectivity()
if not pcbnew.SaveBoard(board_path, board):
    raise RuntimeError('KiCad failed to save the filled board')
print('KiCad', pcbnew.GetBuildVersion(), 'filled and saved', len(board.Zones()), 'zones / rule areas')
