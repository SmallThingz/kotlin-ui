# The host supplies the ABI, Linux adapters and Rust static library.
QT += widgets concurrent network dbus
CONFIG += c++20
SOURCES += "$$PWD/main.cpp"
INCLUDEPATH += "$$PWD"
HEADERS += $$files("$$PWD/*.hpp")
