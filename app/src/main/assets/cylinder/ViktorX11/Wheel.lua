-- Wheel, reworked for HomeUp Next so the pages join up.
--
-- Every icon keeps its own row and moves along that row's circle (centre: the bottom of the
-- screen, as before) by exactly the distance it would have moved when sliding flat. So the icon
-- pitch along every row is the normal column pitch, and the first column of the next page sits
-- exactly one pitch after the last column of this one (pages are laid out as one long strip, one
-- grid of columns after the other). The bend grows from nothing as you start swiping to the full
-- wheel by about a third of the way, so nothing jumps at the start.
return function(page, offset, screen_width, screen_height)
  page.layer.x = page.layer.x + offset
  local width = page.width
  local percent = offset / width
  local cols = page.max_columns

  -- Column pitch, from the icons' own positions (widgets are left out).
  local small = nil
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
  local strip = pitch * cols                -- distance from a page to the next one

  -- How far the wheel is bent: 0 at rest, 1 from a third of the way through a swipe.
  local d = math.abs(percent - math.floor(percent + 0.5))
  local bend = math.min(1, d * 3)

  for i, icon in subviews(page) do
    local cx, cy = icon:center()
    local u = (cx - width / 2) - percent * strip          -- distance from the middle, along the strip
    local r = screen_height - cy                          -- this row's radius around the pivot
    local k = bend / r                                    -- curvature of this row
    local tx, ty, angle
    if k < 1e-6 then
      tx, ty, angle = u - (cx - width / 2), 0, 0
    else
      angle = k * u
      tx = math.sin(angle) / k - (cx - width / 2)
      ty = (1 - math.cos(angle)) / k
    end
    icon:rotate(angle, 0, 0, 1)
    icon:translate(tx, ty, 0)
  end
end
