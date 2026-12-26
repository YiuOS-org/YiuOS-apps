package org.yiuos.shared

/** The YiuOS line symbols, on a 24 by 24 grid. Drawn in the shared design. */
enum class Symbols(internal vararg val parts: Part) {
    Store(Part("M5.5 8.5h13l1 11h-15zM8.5 11V7a3.5 3.5 0 017 0v4")),
    Back(Part("M15 5l-7 7 7 7")),
    Forward(Part("M9 5l7 7-7 7")),
    Expand(Part("M6 9l6 6 6-6")),
    Check(Part("M5 12.5l4.5 4.5L19 7.5")),
    Plus(Part("M12 5v14M5 12h14")),
    Close(Part("M6 6l12 12M18 6L6 18")),
    User(
        Part("M8 8a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z"),
        Part("M4.5 20c1-4 4-5.5 7.5-5.5s6.5 1.5 7.5 5.5"),
    ),
    Mic(
        Part("M12 3h0a3 3 0 0 1 3 3v5a3 3 0 0 1 -3 3h-0a3 3 0 0 1 -3 -3v-5a3 3 0 0 1 3 -3z"),
        Part("M5.5 11.5a6.5 6.5 0 0013 0M12 18v3"),
    ),
    Pin(Part("M9 3.5h6l-1 6 3.5 4h-11l3.5-4zM12 13.5V21")),
    Tabs(
        Part("M7 8h6a3 3 0 0 1 3 3v6a3 3 0 0 1 -3 3h-6a3 3 0 0 1 -3 -3v-6a3 3 0 0 1 3 -3z"),
        Part("M8.5 4.5H17A2.5 2.5 0 0119.5 7v8.5"),
    ),
    Copy(
        Part("M11 8.5h6a2.5 2.5 0 0 1 2.5 2.5v7a2.5 2.5 0 0 1 -2.5 2.5h-6a2.5 2.5 0 0 1 -2.5 -2.5v-7a2.5 2.5 0 0 1 2.5 -2.5z"),
        Part("M15.5 5.5v-.5a1.5 1.5 0 00-1.5-1.5H6A1.5 1.5 0 004.5 5v9A1.5 1.5 0 006 15.5"),
    ),
    Delete(Part("M4.5 6.5h15M9 6V4h6v2M6.5 6.5l1 13.5h9l1-13.5")),
    Bolt(Part("M13 3L5.5 13.5H12L11 21l7.5-10.5H12z")),
    Grid(Part("M4 9h16M4 15h16M9 4v16M15 4v16")),
    More(
        Part("M3.6 12a1.9 1.9 0 1 0 3.8 0a1.9 1.9 0 1 0 -3.8 0z", fill = true, stroke = 0f),
        Part("M10.1 12a1.9 1.9 0 1 0 3.8 0a1.9 1.9 0 1 0 -3.8 0z", fill = true, stroke = 0f),
        Part("M16.6 12a1.9 1.9 0 1 0 3.8 0a1.9 1.9 0 1 0 -3.8 0z", fill = true, stroke = 0f),
    ),
    Down(Part("M12 4v11M7 10.5l5 5 5-5M5 20h14")),
    List(
        Part("M10 6h10M10 12h10M10 18h10M3.5 6l1.3 1.3L7 5M3.5 12l1.3 1.3L7 11M3.5 18l1.3 1.3L7 17"),
    ),
    Bell(Part("M6 16.5V11a6 6 0 0112 0v5.5l1.5 1.5h-15zM10 21h4")),
    Calendar(
        Part("M7 5.5h10a3 3 0 0 1 3 3v9a3 3 0 0 1 -3 3h-10a3 3 0 0 1 -3 -3v-9a3 3 0 0 1 3 -3z"),
        Part("M4 10.5h16M8.5 3v4M15.5 3v4"),
    ),
    Phone(
        Part("M7.2 3.6l2.3-.5c.5-.1 1 .2 1.2.6l1.2 2.9c.2.4.1.9-.3 1.2L10 9.2c.9 2 2.7 3.8 4.8 4.8l1.4-1.6c.3-.4.8-.5 1.2-.3l2.9 1.2c.4.2.7.7.6 1.2l-.5 2.3c-.3 1.5-1.6 2.7-3.2 2.6C10.6 19 5 13.4 4.6 6.8c-.1-1.6 1.1-2.9 2.6-3.2z", fill = true, stroke = 0f),
    ),
    Message(
        Part("M12 4c5 0 9 3.2 9 7.2s-4 7.2-9 7.2c-.9 0-1.7-.1-2.5-.3L5.6 20c-.5.2-1-.2-.9-.7l.5-2.7C3.8 15.3 3 13.4 3 11.2 3 7.2 7 4 12 4z", fill = true, stroke = 0f),
    ),
    Camera(
        Part("M4.5 12a7.5 7.5 0 1 0 15 0a7.5 7.5 0 1 0 -15 0z", stroke = 2.2f),
        Part("M8.8 12a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0z", fill = true, stroke = 0f),
    ),
    Browser(
        Part("M3.8 12a8.2 8.2 0 1 0 16.4 0a8.2 8.2 0 1 0 -16.4 0z"),
        Part("M15.8 8.2l-2.3 5.3-5.3 2.3 2.3-5.3z", fill = true, stroke = 0f),
    ),
    Settings(
        Part("M12 3.5l7.3 4.25v8.5L12 20.5l-7.3-4.25v-8.5z"),
        Part("M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z"),
    ),
    File(
        Part("M3.5 7c0-1.1.9-2 2-2h4l2 2.3h7c1.1 0 2 .9 2 2V17c0 1.1-.9 2-2 2h-13c-1.1 0-2-.9-2-2z", fill = true, stroke = 0f),
    ),
    Note(Part("M6 7h12M6 12h12M6 17h7", stroke = 2.2f)),
    Calculator(Part("M8 5v6M5 8h6M14 8h5M5.5 14l5 5M10.5 14l-5 5M14 15h5M14 18.5h5")),
    Lock(
        Part("M8 10.5h8a3 3 0 0 1 3 3v4a3 3 0 0 1 -3 3h-8a3 3 0 0 1 -3 -3v-4a3 3 0 0 1 3 -3z", fill = true),
        Part("M8.5 10V7.5a3.5 3.5 0 017 0V10"),
    ),
    Battery(
        Part("M10 5h4a3 3 0 0 1 3 3v10a3 3 0 0 1 -3 3h-4a3 3 0 0 1 -3 -3v-10a3 3 0 0 1 3 -3z"),
        Part("M10 2.5h4M12.5 9l-2.5 4h4l-2.5 4"),
    ),
    Sim(Part("M7 3h7l4 4v14H7z"), Part("M10 12h5v5h-5z")),
    Play(Part("M8 5l11 7-11 7z", fill = true, stroke = 0f)),
    Pause(Part("M7 5h3.5v14H7zM13.5 5H17v14h-3.5z", fill = true, stroke = 0f)),
    Next(Part("M5 5.5l9 6.5-9 6.5zM16 5.5h2.5v13H16z", fill = true, stroke = 0f)),
    Prev(Part("M19 5.5L10 12l9 6.5zM8 5.5H5.5v13H8z", fill = true, stroke = 0f)),
    Search(Part("M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0z"), Part("M16 16l4 4")),
    Warning(Part("M12 4l9 16H3zM12 10v4.5M12 17.2v.1")),
    Info(Part("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0z"), Part("M12 11v5M12 7.8v.1")),
    Move(Part("M12 4v16M4 12h16M9 7l3-3 3 3M9 17l3 3 3-3M7 9l-3 3 3 3M17 9l3 3-3 3")),
    Theme(
        Part("M12 3c1.2 5 4 7.8 9 9-5 1.2-7.8 4-9 9-1.2-5-4-7.8-9-9 5-1.2 7.8-4 9-9z", fill = true, stroke = 0f),
    ),
    Clock(Part("M3.8 12a8.2 8.2 0 1 0 16.4 0a8.2 8.2 0 1 0 -16.4 0z"), Part("M12 7v5l3.3 2")),
    Send(Part("M12 19V5M6 11l6-6 6 6")),
    Silent(Part("M6 16.5V11a6 6 0 0112 0v5.5l1.5 1.5h-15zM10 21h4M4 4l16 16")),
    Photo(
        Part("M6.5 5h11a3 3 0 0 1 3 3v8a3 3 0 0 1 -3 3h-11a3 3 0 0 1 -3 -3v-8a3 3 0 0 1 3 -3z"),
        Part("M7.5 10a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0 -3 0zM5 17l5-4 3 2.5 3-2.5 4 3.5"),
    ),
    Undo(Part("M8 5L4 9l4 4M4 9h10a5.5 5.5 0 010 11H9")),
    Share(Part("M12 15V4M8 8l4-4 4 4M5 13v5a2 2 0 002 2h10a2 2 0 002-2v-5")),
    Home(Part("M4 11l8-7 8 7v8a1 1 0 01-1 1H5a1 1 0 01-1-1z")),
    Page(Part("M7 3.5h7l4 4V20a.5.5 0 01-.5.5h-11A.5.5 0 016 20V4a.5.5 0 01.5-.5zM14 3.5V8h4")),
    Finger(Part("M7 11a5 5 0 0110 0c0 4-.5 6-1.5 8.500M10 11a2 2 0 014 0c0 4-.5 6.5-2 9M7 14.5c0 1.5-.2 2.5-.8 4")),
    Swap(Part("M8 4v15M4.5 15.5L8 19l3.5-3.5M16 20V5M12.5 8.5L16 5l3.5 3.5")),
    Erase(Part("M9 6h11v12H9l-5.5-6zM12 9.5l5 5M17 9.5l-5 5")),
    Minus(Part("M5 12h14")),
    Tag(Part("M4 4h8l8 8-8 8-8-8zM8.5 8.5v.1")),
    Front(Part("M12 20V7M6 12.500L12 6.500l6 6M5 3.500h14")),
    Behind(Part("M12 4v13M6 11.500l6 6 6-6M5 20.500h14")),
    Words(Part("M5 7V5h14v2M12 5v14M9 19h6")),
    Star(Part("M12 4l2.400 5 5.600.700-4.100 3.800 1.100 5.500-5-2.800L7 19l1.100-5.500L4 9.700 9.600 9z")),
    App(Part("M9 4h6a5 5 0 0 1 5 5v6a5 5 0 0 1 -5 5h-6a5 5 0 0 1 -5 -5v-6a5 5 0 0 1 5 -5z"), Part("M12 8.500v7M8.500 12h7")),
    Widget(
        Part("M6.500 4h11a2.500 2.500 0 0 1 2.500 2.500v2a2.500 2.500 0 0 1 -2.500 2.500h-11a2.500 2.500 0 0 1 -2.500 -2.500v-2a2.500 2.500 0 0 1 2.500 -2.500z"),
        Part("M6 14h3a2 2 0 0 1 2 2v2a2 2 0 0 1 -2 2h-3a2 2 0 0 1 -2 -2v-2a2 2 0 0 1 2 -2zM16 14h2a2 2 0 0 1 2 2v2a2 2 0 0 1 -2 2h-2a2 2 0 0 1 -2 -2v-2a2 2 0 0 1 2 -2z"),
    ),
    Dock(Part("M7.500 3.500h9a4 4 0 0 1 4 4v9a4 4 0 0 1 -4 4h-9a4 4 0 0 1 -4 -4v-9a4 4 0 0 1 4 -4zM7 16.500h10")),
    Drawer(Part("M5 6h.1M12 6h.1M19 6h.1M5 12h.1M12 12h.1M19 12h.1M5 18h.1M12 18h.1M19 18h.1", stroke = 3.5f)),
    Grip(Part("M5 8h14M5 12h14M5 16h14")),
    Hand(Part("M9 12V5.500a1.500 1.500 0 013 0V11l5 1.200a2 2 0 011.500 2.300L17.500 20H10l-4.500-5.500a1.500 1.500 0 012.200-2z")),
    Alarm(Part("M5 13a7 7 0 1 0 14 0a7 7 0 1 0 -14 0z"), Part("M12 9.500V13l2.500 1.500M3.500 7L7 4M20.500 7L17 4")),
    Globe(Part("M3.500 12a8.500 8.500 0 1 0 17 0a8.500 8.500 0 1 0 -17 0z"), Part("M3.500 12h17M12 3.500c5 5 5 12 0 17M12 3.500c-5 5-5 12 0 17")),
    Stopwatch(Part("M5 13.500a7 7 0 1 0 14 0a7 7 0 1 0 -14 0z"), Part("M12 13.500V10M10 3.500h4M17.500 7.500L19 6")),
    Sand(Part("M7 3.500h10M7 20.500h10M8 3.500c0 5 8 6 8 11v6M16 3.500c0 5-8 6-8 11v6")),
    Moon(Part("M19.500 14A8 8 0 0110 4.500a8 8 0 109.500 9.500z")),
    Edit(Part("M4 20l1-4.500L16 4.500l3.500 3.500L8.500 19z")),
    Volume(Part("M4 9.500v5h3.500L12 18.500v-13L7.500 9.500zM15.500 9a4 4 0 010 6M18 6.500a8 8 0 010 11")),
    Up(Part("M5 15l7-7 7 7")),
    Offline(Part("M4 9c2-2 5-3.5 8-3.5s6 1.5 8 3.500M7.5 13c2.5-2.3 6.5-2.3 9 0M4 4l16 16M11 17.5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0z"));
}

/** One line or shape of a symbol. A stroke of 0 means it is only filled. */
class Part(val path: String, val fill: Boolean = false, val stroke: Float = 2f)
