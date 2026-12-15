-- Wheel, adjusted for HomeUp Next so neighbouring pages join up.
--
-- Same wheel as before: the icons ride on a wheel under the screen and tilt with it. The icons
-- of every page sit on one continuous wheel, one grid of columns after the other, so the first
-- column of the next page follows the last column of this one at the normal column pitch.
-- Columns are spokes (all icons of a column share one angle) and rows are rings around the hub,
-- so higher rows are spaced a little wider and lower rows a little tighter, like a real wheel.
-- The wheel bends in over the first third of a swipe, so nothing jumps when the swipe starts.
local WHEEL_RADIUS = 800   -- dp, from the hub to the middle of the page; bigger = flatter

return function(page, offset, screen_width, screen_height)
  page.layer.x = page.layer.x + offset
  local width = page.width
  local percent = offset / width
  local cols = page.max_columns

  -- Column pitch, from the icons' own positions (widgets are left out).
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
  local strip = pitch * cols                 -- distance from a page to the next one

  -- 0 at rest, 1 from a third of the way through a swipe.
  local bend = math.min(1, math.abs(percent - math.floor(percent + 0.5)) * 3)
  local k = bend / WHEEL_RADIUS              -- curvature of the wheel
  -- The wheel's reference row, near the bottom row: rows above it spread a bit
  -- wider, rows below it tighten a little, so the bottom row never bunches up.
  local top, bottom
  for i, icon in subviews(page) do
    local _, cy = icon:center()
    if not top or cy < top then top = cy end
    if not bottom or cy > bottom then bottom = cy end
  end
  local mid = top + (bottom - top) * 0.9

  for i, icon in subviews(page) do
    local cx, cy = icon:center()
    local dx = cx - width / 2
    local u = dx - percent * strip           -- where the icon is along the strip
    if k < 1e-5 then
      icon:translate(u - dx, 0, 0)
    else
      local theta = k * u
      local ring = 1 / k + (mid - cy)        -- distance from the hub to this icon's row
      local x = ring * math.sin(theta)
      local y = mid + 1 / k - ring * math.cos(theta)
      icon:rotate(theta, 0, 0, 1)
      icon:translate(x - dx, y - cy, 0)
    end
  end
end
