#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import paramiko

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect("121.229.160.2", port=5366, username="root", key_filename=r"C:\Users\Administrator\.ssh\lenscabin_5366_key", timeout=30)
i, o, e = cli.exec_command("grep -n 'Caused by\\|Exception' /opt/lenscabin/logs/merchant.log | tail -25")
print(o.read().decode("utf-8", "ignore")[:4000])
cli.close()
