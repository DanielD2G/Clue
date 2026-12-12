# Check the debug SurfaceView in two SurfaceFlinger dumps and intervening
# FrameTimeline samples. Never infer a bypass just from an empty timeline.
# awk -f front-buffer.awk sf.txt sf_end.txt ft_*.txt
BEGIN { video = "SurfaceView[com.clue.client.debug/com.limelight.Game](BLAST)#" }
FNR == 1 { snapshot = (FILENAME == ARGV[1] || FILENAME == ARGV[2]); layer = "" }
snapshot {
    if (layer != "") {
        if ($0 ~ /visible reason=.*buffer=[0-9]+ frame=[0-9]+/) {
            match($0, /buffer=[0-9]+ frame=[0-9]+/)
            key = layer " " substr($0, RSTART, RLENGTH)
            if (seen[FILENAME] && seen[FILENAME] != key) conflict = 1
            seen[FILENAME] = key
        }
        if ($0 ~ /\| *DEVICE *\|/) device[FILENAME,layer] = 1
        layer = ""
    }
    at = index($0, video)
    if (at && $0 ~ /\(BLAST\)#[0-9]+[[:space:]]*$/) {
        layer = substr($0, at + length(video))
        sub(/[[:space:]]+$/, "", layer)
    }
    next
}
/^Display Frame [0-9]+/ { sampled[FILENAME] = 1 }
/Layer - TX - / && index($0, "SurfaceView[com.clue.client.debug/") { events++ }
END {
    start = seen[ARGV[1]]
    finish = seen[ARGV[2]]
    split(start, a, " ")
    split(finish, b, " ")
    overlay = device[ARGV[1],a[1]] && device[ARGV[2],b[1]]
    for (f in sampled) n++
    printf "SF start=[%s] end=[%s] DEVICE=%d samples=%d videoTransactions=%d\n", start, finish, overlay, n, events
    if (conflict || !start || !finish || n < 2 || n != ARGC - 3) {
        print "INCONCLUSIVE: missing or ambiguous video layer or display samples"
        exit 2
    }
    if (start != finish || !overlay || events) {
        print "Shared overlay not confirmed"
        exit 1
    }
    print "Stable shared overlay observed. Check GL draws and drops before interpreting this run."
}
