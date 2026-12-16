-- Wheel, adjusted for HomeUp Next.
--
-- Each page turns as one rigid piece around a hub below the screen: every icon of the page moves
-- and tilts by the same amount, so the first and last columns stay in step with the middle ones.
-- Neighbouring pages sit one column pitch apart along the wheel (one grid of columns after the
-- other), so the first column of the next page follows the last column of this one. The wheel
-- bends in over the first third of a swipe, so nothing jumps at the start.
local WHEEL_RADIUS = 2200   -- dp, from the hub up to the reference row; bigger = flatter
local REF = 0.85            -- reference row, 0 = top icon row, 1 = bottom icon row. Rows above it
                            -- sit a bit further from their neighbour page, rows below a bit closer
return function(page, offset, screen_width, screen_height)
  page.layer.x = page.layer.x + offset
  local width = page.width
  local percent = offset / width
  local cols = page.max_columns
  local small
  for i, icon in subviews(page) do
    if not small or icon.width < small then small = icon.width end
  end
  local lo, hi
  for i, icon in subviews(page) do
    if icon.width <= small * 1.5 then
      local cx = icon:center()
      if not lo or cx < lo.cx then lo = {cx = cx, col = icon.column} end
      if not hi or cx > hi.cx then hi = {cx = cx, col = icon.column} end
    end
  end
  local pitch = width / cols
  if lo and hi and hi.col > lo.col then pitch = (hi.cx - lo.cx) / (hi.col - lo.col) end
  local strip = pitch * cols
  local bend = math.min(1, math.abs(percent - math.floor(percent + 0.5)) * 3)
  local k = bend / WHEEL_RADIUS
  local top, bottom
  for i, icon in subviews(page) do
    local _, cy = icon:center()
    if not top or cy < top then top = cy end
    if not bottom or cy > bottom then bottom = cy end
  end
  local ref = top + (bottom - top) * REF
  local c = -percent * strip
  if k < 1e-5 then
    for i, icon in subviews(page) do icon:translate(c, 0, 0) end
    return
  end
  local hub = ref + 1 / k
  local phi = c * k
  local cs, sn = math.cos(phi), math.sin(phi)
  for i, icon in subviews(page) do
    local cx, cy = icon:center()
    local dx = cx - width / 2
    local rx, ry = dx, cy - hub
    local nx = rx * cs - ry * sn
    local ny = rx * sn + ry * cs
    icon:rotate(phi, 0, 0, 1)
    icon:translate(nx - dx, ny + hub - cy, 0)
  end
end
