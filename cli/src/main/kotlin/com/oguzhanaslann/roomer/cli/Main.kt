package com.oguzhanaslann.roomer.cli

import kotlin.system.exitProcess

fun main(args: Array<String>) {
    exitProcess(runRoomerCli(args.toList()))
}
