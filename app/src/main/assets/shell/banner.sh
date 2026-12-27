# Welcome banner, once per interactive shell. Delete this file's line in your rc files to hide it.
case $- in *i*) ;; *) return 0 ;; esac
alias ls='ls --color=auto'
alias grep='grep --color=auto'
[ -n "$SA4C_BANNER_SHOWN" ] && return 0
SA4C_BANNER_SHOWN=1
# Once per app start: later tabs and command tabs stay clean. The app removes this mark when it starts.
[ -e "$HOME/.sa4c/banner.shown" ] && return 0
: > "$HOME/.sa4c/banner.shown"
printf '\033[1;36m ███████╗ █████╗ \033[35m██╗  ██╗ ██████╗\n'
printf '\033[36m ██╔════╝██╔══██╗\033[35m██║  ██║██╔════╝\n'
printf '\033[36m ███████╗███████║\033[35m███████║██║\n'
printf '\033[36m ╚════██║██╔══██║\033[35m╚════██║██║\n'
printf '\033[36m ███████║██║  ██║\033[35m     ██║╚██████╗\n'
printf '\033[36m ╚══════╝╚═╝  ╚═╝\033[35m     ╚═╝ ╚═════╝\n'
printf '\033[1;37m          T E R M I N A L\n'
printf '\033[1;32m  DREAM • LEARN • HACK • GROW\033[0m\n\n'
printf 'Welcome to SA4C Terminal!\n'
printf "Type '\033[1;33mmenu\033[0m' to open the main menu.\n\n"
