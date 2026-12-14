"""Unified portable Windows host entry point. No service import before dispatch."""
import sys


def main():
    if len(sys.argv)>1 and sys.argv[1]=='supervise':
        from host_supervisor import main as supervisor_main
        return supervisor_main(sys.argv[2:])
    if len(sys.argv)>1 and sys.argv[1]=='phone-connect':
        from mobile_connect import main as mobile_main
        return mobile_main(sys.argv[2:])
    if len(sys.argv)>1 and sys.argv[1]=='backup':
        from local_backup import main as backup_main
        return backup_main(sys.argv[2:])
    if len(sys.argv)>1 and sys.argv[1]=='certificate':
        from scripts.make_lan_certificate import main as certificate_main
        sys.argv=[sys.argv[0],*sys.argv[2:]]
        return certificate_main()
    from local_launcher import main as launcher_main
    return launcher_main(sys.argv[1:] or ['start'])


if __name__=='__main__': raise SystemExit(main())
